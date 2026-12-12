package com.justenoughoritech.client;

import com.justenoughoritech.accel.AcceleratorConfig;
import com.justenoughoritech.accel.AcceleratorDesigner;
import com.justenoughoritech.accel.AcceleratorLayout;
import com.justenoughoritech.accel.AcceleratorParts;
import com.justenoughoritech.accel.AcceleratorSimulation;
import com.justenoughoritech.network.ReactorConfigPayload;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.joml.Quaternionf;

import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Client-side editor & simulation state for the Particle Accelerator JEI Simulator. */
public final class AcceleratorWorkbench {
    public static final AcceleratorWorkbench INSTANCE = new AcceleratorWorkbench();
    public static final int MAX_HISTORY = 32;

    public enum Symmetry { OFF, X, Z, QUAD }

    private static final ExecutorService DESIGN_EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "JustEnoughOritech Accel Design");
        thread.setDaemon(true);
        return thread;
    });

    public final AcceleratorLayout layout = new AcceleratorLayout(11, 12);
    public AcceleratorParts.Kind selectedPart = AcceleratorParts.Kind.RING;
    public Symmetry symmetry = Symmetry.OFF;

    // Target & simulation configuration
    public AcceleratorDesigner.GoalMode goalMode = AcceleratorDesigner.GoalMode.COLLISION_RECIPE;
    public int selectedRecipeIndex;
    public int customTargetSpeed = 500;
    public AcceleratorSimulation.InjectionMode injectionMode = AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER;
    public AcceleratorSimulation.SwitchOverride switchOverride = AcceleratorSimulation.SwitchOverride.AUTO_AT_TARGET;
    public boolean fullSpeedPerBeam;
    public int maxSimLaps;

    // Flexible Auto-Designer last request
    public AcceleratorDesigner.Request lastRequest = AcceleratorDesigner.Request.compactCollider(500);

    // 2D viewport pan/zoom & animation state
    public float gridZoom = 1.0f;
    public float panX, panZ;
    public boolean playing;
    public int playbackSpeed = 1;
    public int playbackFrameIndex;
    public int blockScrollOffset;

    // 3D PiP preview state
    public final Quaternionf previewOrientation = new Quaternionf().rotateX(0.78f).rotateY(0.62f).normalize();
    public float previewZoom = 1.06f;
    public boolean showBeam3d = true;
    public String blueprintName = "";

    // Simulation result & async designer state
    public AcceleratorSimulation.Result simulation;
    public Component designStatus;
    public String issue;
    private int revision;
    private boolean initializedStarter;
    private ReactorConfigPayload inputsSnapshot;
    private final ArrayDeque<AcceleratorLayout> undoStack = new ArrayDeque<>();
    private final ArrayDeque<AcceleratorLayout> redoStack = new ArrayDeque<>();
    private boolean designing;
    private CompletableFuture<AcceleratorDesigner.Result> designFuture;
    private AtomicBoolean designCancelled;
    private long designGeneration;

    static {
        ClientRuntimeConfig.onStateInvalidated = INSTANCE::invalidateServerState;
    }

    private AcceleratorWorkbench() {}

    public int revision() { return revision; }
    public boolean designing() { return designing; }

    public void ensureInitialized() {
        if (initializedStarter) return;
        initializedStarter = true;
        // Build a working 500 J starter octagonal collider so the simulator is immediately alive & intuitive on first open!
        var starter = AcceleratorDesigner.design(
                AcceleratorDesigner.Request.compactCollider(500),
                ClientRuntimeConfig.acceleratorConfig());
        layout.replaceWith(starter.layout());
        blueprintName = "Starter 500J";
        revision++;
        resimulate();
    }

    public void refreshServerState() {
        var snapshot = ClientRuntimeConfig.snapshot();
        if (snapshot == null || snapshot == inputsSnapshot) return;
        inputsSnapshot = snapshot;
        if (!snapshot.acceleratorCompatible()) {
            issue = snapshot.acceleratorIssue();
            ClientRuntimeConfig.setAcceleratorRuntimeCheck(false, issue);
            return;
        }
        // Verify all 5 accelerator blocks exist in the client registry
        for (String blockId : List.of(
                AcceleratorParts.CONTROLLER_BLOCK, AcceleratorParts.RING_BLOCK,
                AcceleratorParts.MOTOR_BLOCK, AcceleratorParts.SENSOR_BLOCK, AcceleratorParts.COLLECTOR_BLOCK)) {
            Identifier id = Identifier.tryParse(blockId);
            if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) {
                issue = "gui.just_enough_oritech.missing_blocks";
                ClientRuntimeConfig.setAcceleratorRuntimeCheck(false, issue);
                return;
            }
        }
        issue = null;
        ClientRuntimeConfig.setAcceleratorRuntimeCheck(true, null);
        if (selectedRecipeIndex >= snapshot.collisionRecipes().size()) {
            selectedRecipeIndex = 0;
        }
        resimulate();
    }

    public void invalidateServerState() {
        cancelAutoDesign();
        inputsSnapshot = null;
        issue = null;
        simulation = null;
        playing = false;
        playbackFrameIndex = 0;
        designStatus = null;
    }

    public List<ReactorConfigPayload.CollisionRecipe> recipes() {
        return ClientRuntimeConfig.collisionRecipes();
    }

    public ReactorConfigPayload.CollisionRecipe selectedRecipe() {
        var list = recipes();
        if (list.isEmpty()) return null;
        selectedRecipeIndex = Math.floorMod(selectedRecipeIndex, list.size());
        return list.get(selectedRecipeIndex);
    }

    public int effectiveTargetSpeed() {
        AcceleratorConfig cfg = ClientRuntimeConfig.acceleratorConfig();
        return switch (goalMode) {
            case COLLISION_RECIPE -> {
                var r = selectedRecipe();
                yield r != null ? r.energyJoules() : customTargetSpeed;
            }
            case BLACK_HOLE -> cfg.blackHoleSpeed();
            case END_PORTAL -> cfg.endPortalSpeed();
            case NETHER_PORTAL -> cfg.netherPortalSpeed();
            case CUSTOM_SPEED -> customTargetSpeed;
        };
    }

    public AcceleratorTargetPickerScreen.TargetChoice currentTargetChoice() {
        if (goalMode == AcceleratorDesigner.GoalMode.COLLISION_RECIPE) {
            var r = selectedRecipe();
            if (r != null) return new AcceleratorTargetPickerScreen.TargetChoice.RecipeChoice(selectedRecipeIndex, r);
        }
        return new AcceleratorTargetPickerScreen.TargetChoice.SpecialChoice(goalMode, effectiveTargetSpeed());
    }

    public void applyTargetChoice(AcceleratorTargetPickerScreen.TargetChoice choice) {
        if (choice == null) return;
        if (choice instanceof AcceleratorTargetPickerScreen.TargetChoice.RecipeChoice rc) {
            var list = recipes();
            if (!list.isEmpty()) {
                goalMode = AcceleratorDesigner.GoalMode.COLLISION_RECIPE;
                selectedRecipeIndex = Math.floorMod(rc.recipeIndex(), list.size());
                if (injectionMode == AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH) {
                    injectionMode = AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER;
                }
            }
        } else if (choice instanceof AcceleratorTargetPickerScreen.TargetChoice.SpecialChoice sc) {
            goalMode = sc.mode();
            if (sc.mode() == AcceleratorDesigner.GoalMode.NETHER_PORTAL
                    || sc.mode() == AcceleratorDesigner.GoalMode.END_PORTAL
                    || sc.mode() == AcceleratorDesigner.GoalMode.BLACK_HOLE) {
                injectionMode = AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH;
            } else if (sc.mode() == AcceleratorDesigner.GoalMode.CUSTOM_SPEED) {
                customTargetSpeed = Math.max(1, sc.speedMetersPerSec());
            }
        }
        resimulate();
    }

    public void cycleTarget(int delta) {
        var list = recipes();
        int totalSlots = list.size() + 4; // recipes + Nether + End + Black Hole + Custom
        int currentSlot = switch (goalMode) {
            case COLLISION_RECIPE -> list.isEmpty() ? 0 : Math.floorMod(selectedRecipeIndex, list.size());
            case NETHER_PORTAL -> list.size();
            case END_PORTAL -> list.size() + 1;
            case BLACK_HOLE -> list.size() + 2;
            case CUSTOM_SPEED -> list.size() + 3;
        };
        int next = Math.floorMod(currentSlot + delta, totalSlots);
        if (next < list.size()) {
            goalMode = AcceleratorDesigner.GoalMode.COLLISION_RECIPE;
            selectedRecipeIndex = next;
            if (injectionMode == AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH) {
                injectionMode = AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER;
            }
        } else if (next == list.size()) {
            goalMode = AcceleratorDesigner.GoalMode.NETHER_PORTAL;
            injectionMode = AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH;
        } else if (next == list.size() + 1) {
            goalMode = AcceleratorDesigner.GoalMode.END_PORTAL;
            injectionMode = AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH;
        } else if (next == list.size() + 2) {
            goalMode = AcceleratorDesigner.GoalMode.BLACK_HOLE;
            injectionMode = AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH;
        } else {
            goalMode = AcceleratorDesigner.GoalMode.CUSTOM_SPEED;
        }
        resimulate();
    }

    public void cycleInjectionMode() {
        var modes = AcceleratorSimulation.InjectionMode.values();
        injectionMode = modes[(injectionMode.ordinal() + 1) % modes.length];
        resimulate();
    }

    public void cycleSymmetry() {
        var vals = Symmetry.values();
        symmetry = vals[(symmetry.ordinal() + 1) % vals.length];
    }

    public void pushUndo() {
        undoStack.push(layout.copy());
        while (undoStack.size() > MAX_HISTORY) undoStack.removeLast();
        redoStack.clear();
    }

    public boolean canUndo() { return !undoStack.isEmpty(); }
    public boolean canRedo() { return !redoStack.isEmpty(); }

    public void undo() {
        if (undoStack.isEmpty()) return;
        redoStack.push(layout.copy());
        layout.replaceWith(undoStack.pop());
        markModified();
    }

    public void redo() {
        if (redoStack.isEmpty()) return;
        undoStack.push(layout.copy());
        layout.replaceWith(redoStack.pop());
        markModified();
    }

    public void paint(int x, int z, AcceleratorParts.Kind kind) {
        if (x < 0 || x >= layout.width() || z < 0 || z >= layout.length()) return;
        layout.set(x, z, kind);
        int mx = layout.width() - 1 - x;
        int mz = layout.length() - 1 - z;
        if (symmetry == Symmetry.X || symmetry == Symmetry.QUAD) layout.set(mx, z, kind);
        if (symmetry == Symmetry.Z || symmetry == Symmetry.QUAD) layout.set(x, mz, kind);
        if (symmetry == Symmetry.QUAD) layout.set(mx, mz, kind);
        markModified();
    }

    public void resize(int newWidth, int newLength) {
        pushUndo();
        layout.resize(newWidth, newLength);
        panX = 0f;
        panZ = 0f;
        gridZoom = 1.0f;
        markModified();
    }

    public void clearLayout() {
        pushUndo();
        layout.clear();
        markModified();
    }

    public void loadBlueprint(String name, AcceleratorLayout loaded) {
        if (loaded == null) return;
        pushUndo();
        layout.replaceWith(loaded);
        blueprintName = name == null ? "" : name;
        panX = 0f;
        panZ = 0f;
        gridZoom = 1.0f;
        initializedStarter = true;
        markModified();
    }

    public void resetPreviewView() {
        previewOrientation.set(new Quaternionf().rotateX(0.78f).rotateY(0.62f).normalize());
        previewZoom = 1.06f;
    }

    public void markModified() {
        revision++;
        designStatus = null;
        playbackFrameIndex = 0;
        resimulate();
    }

    public void resimulate() {
        if (layout.totalBlocks() == 0) {
            simulation = null;
            return;
        }
        var params = new AcceleratorSimulation.SimParams(
                effectiveTargetSpeed(), injectionMode, switchOverride, fullSpeedPerBeam, 8_000, maxSimLaps);
        simulation = AcceleratorSimulation.simulate(layout, ClientRuntimeConfig.acceleratorConfig(), params);
        playbackFrameIndex = 0;
    }

    public void stepPlayback() {
        if (!playing || simulation == null || simulation.frames().isEmpty()) return;
        int count = simulation.frames().size();
        playbackFrameIndex = (playbackFrameIndex + Math.max(1, playbackSpeed)) % count;
    }

    public void startAutoDesign(AcceleratorDesigner.Request request) {
        cancelAutoDesign();
        lastRequest = request;
        goalMode = request.goalMode();
        if (goalMode == AcceleratorDesigner.GoalMode.CUSTOM_SPEED) {
            customTargetSpeed = request.targetValue();
        }
        injectionMode = switch (request.injectionPlan()) {
            case AUTO_DELAYED -> AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER;
            case SIMULTANEOUS -> AcceleratorSimulation.InjectionMode.SIMULTANEOUS_COLLIDER;
            case SWITCH_EJECTOR -> AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH;
        };

        var cancelled = new AtomicBoolean();
        designCancelled = cancelled;
        designing = true;
        long gen = ++designGeneration;
        AcceleratorConfig cfg = ClientRuntimeConfig.acceleratorConfig();
        designFuture = CompletableFuture.supplyAsync(
                () -> AcceleratorDesigner.design(request, cfg, cancelled), DESIGN_EXECUTOR);
        designFuture.whenComplete((result, error) -> {
            var mc = net.minecraft.client.Minecraft.getInstance();
            mc.execute(() -> {
                if (gen != designGeneration || cancelled.get()) return;
                designing = false;
                if (error != null || result == null || result.layout() == null) {
                    designStatus = Component.translatable("gui.just_enough_oritech.accel.design_unmet");
                    return;
                }
                pushUndo();
                layout.replaceWith(result.layout());
                simulation = result.simulation();
                revision++;
                panX = 0f;
                panZ = 0f;
                gridZoom = 1.0f;
                playbackFrameIndex = 0;
                playing = true;
                designStatus = Component.translatable(result.statusKey(),
                        result.layout().width(), result.layout().length(), result.motorCount());
            });
        });
    }

    public void cancelAutoDesign() {
        designGeneration++;
        if (designCancelled != null) designCancelled.set(true);
        designing = false;
    }
}
