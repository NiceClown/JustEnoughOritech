package com.justenoughoritech.client;

import com.justenoughoritech.accel.AcceleratorConfig;
import com.justenoughoritech.accel.AcceleratorDesigner;
import com.justenoughoritech.accel.AcceleratorLayout;
import com.justenoughoritech.accel.AcceleratorParts;
import com.justenoughoritech.accel.AcceleratorSimulation;
import com.justenoughoritech.network.ReactorConfigPayload;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.joml.Quaternionf;

import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Client-side editor and simulation state for the Particle Accelerator Simulator. */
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
    public String selectedRecipeId = "";
    public int customTargetSpeed = 500;
    public AcceleratorDesigner.Priority simplePriority = AcceleratorDesigner.Priority.BALANCED;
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

    // 3D PiP preview state (slight tilt top-down, pan-first controls for flat accelerators)
    public final Quaternionf previewOrientation = AssemblyPreview.defaultAcceleratorOrientation();
    public float previewZoom = 1.0f;
    public float previewPanX, previewPanZ;
    public boolean showBeam3d = true;
    public String blueprintName = "";
    private boolean autoNamedBlueprint = true;

    // Simulation result & async designer state
    public AcceleratorSimulation.Result simulation;
    public AcceleratorDesigner.Result lastDesignResult;
    public Component designStatus;
    public boolean designStatusWarning;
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
        boolean plugPlay = ClientPreferences.INSTANCE.autoDesignRedstone();
        var req = buildSimpleRequest(plugPlay);
        var starter = AcceleratorDesigner.design(req, ClientRuntimeConfig.acceleratorConfig());
        layout.replaceWith(starter.layout());
        simulation = starter.simulation();
        lastRequest = req;
        lastDesignResult = starter;
        playing = true;
        String unit = req.goalMode().isCollisionGoal() ? "J" : "m/s";
        blueprintName = req.targetValue() + unit + " " + starter.layout().width() + "x" + starter.layout().length();
        autoNamedBlueprint = true;
        resetPreviewView();
        revision++;
        if (simulation == null) resimulate();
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
            ResourceLocation id = ResourceLocation.tryParse(blockId);
            if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) {
                issue = "gui.just_enough_oritech.missing_blocks";
                ClientRuntimeConfig.setAcceleratorRuntimeCheck(false, issue);
                return;
            }
        }
        issue = null;
        ClientRuntimeConfig.setAcceleratorRuntimeCheck(true, null);
        syncSelectedRecipeAfterReload(snapshot.collisionRecipes());
        if (!snapshot.acceleratorConfig().isSpecialGoalEnabled(goalMode)) {
            goalMode = snapshot.collisionRecipes().isEmpty()
                    ? AcceleratorDesigner.GoalMode.CUSTOM_SPEED
                    : AcceleratorDesigner.GoalMode.COLLISION_RECIPE;
        }
        resimulate();
    }

    /** Preserves the active custom/vanilla recipe across live {@code /reload} even if its energy (and sort order) changed. */
    void syncSelectedRecipeAfterReload(List<ReactorConfigPayload.CollisionRecipe> recipes) {
        if (recipes == null || recipes.isEmpty()) {
            selectedRecipeIndex = 0;
            return;
        }
        if (selectedRecipeId != null && !selectedRecipeId.isBlank()) {
            for (int i = 0; i < recipes.size(); i++) {
                if (selectedRecipeId.equals(recipes.get(i).recipeId())) {
                    selectedRecipeIndex = i;
                    return;
                }
            }
        }
        if (selectedRecipeIndex < 0 || selectedRecipeIndex >= recipes.size()) {
            selectedRecipeIndex = 0;
        }
        selectedRecipeId = recipes.get(selectedRecipeIndex).recipeId();
    }

    public void invalidateServerState() {
        cancelAutoDesign();
        inputsSnapshot = null;
        issue = null;
        simulation = null;
        lastDesignResult = null;
        playing = false;
        playbackFrameIndex = 0;
        designStatus = null;
        designStatusWarning = false;
    }

    public List<ReactorConfigPayload.CollisionRecipe> recipes() {
        return ClientRuntimeConfig.collisionRecipes();
    }

    public ReactorConfigPayload.CollisionRecipe selectedRecipe() {
        var list = recipes();
        if (list.isEmpty()) return null;
        selectedRecipeIndex = Math.floorMod(selectedRecipeIndex, list.size());
        var recipe = list.get(selectedRecipeIndex);
        selectedRecipeId = recipe.recipeId();
        return recipe;
    }

    public int effectiveTargetSpeed() {
        AcceleratorConfig cfg = ClientRuntimeConfig.acceleratorConfig();
        return switch (goalMode) {
            case COLLISION_RECIPE -> {
                var r = selectedRecipe();
                yield r != null ? r.energyJoules() : customTargetSpeed;
            }
            case BLACK_HOLE -> cfg.requiredBlackHoleSpeed();
            case END_PORTAL -> cfg.requiredEndPortalEnergy();
            case NETHER_PORTAL -> cfg.requiredNetherPortalEnergy();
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

    private boolean setTargetChoiceFields(AcceleratorTargetPickerScreen.TargetChoice choice) {
        if (choice == null) return false;
        if (choice instanceof AcceleratorTargetPickerScreen.TargetChoice.RecipeChoice rc) {
            var list = recipes();
            if (!list.isEmpty()) {
                goalMode = AcceleratorDesigner.GoalMode.COLLISION_RECIPE;
                selectedRecipeIndex = Math.floorMod(rc.recipeIndex(), list.size());
                selectedRecipeId = list.get(selectedRecipeIndex).recipeId();
                if (injectionMode == AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH) {
                    injectionMode = AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER;
                }
            }
        } else if (choice instanceof AcceleratorTargetPickerScreen.TargetChoice.SpecialChoice sc) {
            goalMode = sc.mode();
            if (sc.mode() == AcceleratorDesigner.GoalMode.BLACK_HOLE) {
                injectionMode = AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH;
            } else if (sc.mode() == AcceleratorDesigner.GoalMode.NETHER_PORTAL
                    || sc.mode() == AcceleratorDesigner.GoalMode.END_PORTAL) {
                if (injectionMode == AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH
                        || injectionMode == AcceleratorSimulation.InjectionMode.SINGLE_BEAM_LOOP) {
                    injectionMode = AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER;
                }
            } else if (sc.mode() == AcceleratorDesigner.GoalMode.CUSTOM_SPEED) {
                customTargetSpeed = Math.clamp(sc.speedMetersPerSec(), 1, AcceleratorConfig.MAX_DESIGN_TARGET);
            }
        }
        return true;
    }

    public void applyTargetChoice(AcceleratorTargetPickerScreen.TargetChoice choice) {
        if (!setTargetChoiceFields(choice)) return;
        resimulate();
    }

    public AcceleratorDesigner.Request buildSimpleRequest(boolean includeRedstone) {
        var mode = goalMode != null ? goalMode : AcceleratorDesigner.GoalMode.COLLISION_RECIPE;
        int target = Math.max(1, effectiveTargetSpeed());
        var plan = mode == AcceleratorDesigner.GoalMode.CUSTOM_SPEED
                ? AcceleratorDesigner.InjectionPlan.SWITCH_EJECTOR
                : AcceleratorDesigner.Request.defaultPlan(mode);
        int footprint = plan == AcceleratorDesigner.InjectionPlan.SWITCH_EJECTOR ? 96 : 64;
        return new AcceleratorDesigner.Request(
                mode, target, plan,
                0, 0, 0, footprint,
                simplePriority,
                true, false, includeRedstone);
    }

    public void applySimpleTargetChoice(AcceleratorTargetPickerScreen.TargetChoice choice) {
        if (!setTargetChoiceFields(choice)) return;
        autoBuildCurrentTarget(ClientPreferences.INSTANCE.autoDesignRedstone());
    }

    public boolean isSimpleAutoRedstoneActive() {
        if (designing) return ClientPreferences.INSTANCE.autoDesignRedstone();
        if (layout.trackBlocks() > 0) return layout.hasRedstone();
        return ClientPreferences.INSTANCE.autoDesignRedstone();
    }

    public void toggleSimpleAutoRedstone() {
        boolean next = !isSimpleAutoRedstoneActive();
        ClientPreferences.INSTANCE.setAutoDesignRedstone(next);
        autoBuildCurrentTarget(next);
    }

    public void autoBuildCurrentTarget(boolean includeRedstone) {
        var req = buildSimpleRequest(includeRedstone);
        net.minecraft.client.Minecraft mc = null;
        try {
            mc = net.minecraft.client.Minecraft.getInstance();
        } catch (Throwable ignored) {
        }
        if (mc != null) {
            startAutoDesign(req);
        } else {
            cancelAutoDesign();
            lastRequest = req;
            goalMode = req.goalMode();
            if (goalMode == AcceleratorDesigner.GoalMode.CUSTOM_SPEED) {
                customTargetSpeed = req.targetValue();
            }
            injectionMode = switch (req.injectionPlan()) {
                case AUTO_DELAYED -> AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER;
                case SIMULTANEOUS -> AcceleratorSimulation.InjectionMode.SIMULTANEOUS_COLLIDER;
                case SWITCH_EJECTOR -> AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH;
            };
            var res = AcceleratorDesigner.design(req, ClientRuntimeConfig.acceleratorConfig());
            applyCompletedDesign(req, res, null);
        }
    }

    public void cycleTarget(int delta) {
        var list = recipes();
        var cfg = ClientRuntimeConfig.acceleratorConfig();
        var specials = new java.util.ArrayList<AcceleratorDesigner.GoalMode>(4);
        if (cfg.isSpecialGoalEnabled(AcceleratorDesigner.GoalMode.NETHER_PORTAL)) {
            specials.add(AcceleratorDesigner.GoalMode.NETHER_PORTAL);
        }
        if (cfg.isSpecialGoalEnabled(AcceleratorDesigner.GoalMode.END_PORTAL)) {
            specials.add(AcceleratorDesigner.GoalMode.END_PORTAL);
        }
        if (cfg.isSpecialGoalEnabled(AcceleratorDesigner.GoalMode.BLACK_HOLE)) {
            specials.add(AcceleratorDesigner.GoalMode.BLACK_HOLE);
        }
        specials.add(AcceleratorDesigner.GoalMode.CUSTOM_SPEED);

        int totalSlots = list.size() + specials.size();
        int currentSlot;
        if (goalMode == AcceleratorDesigner.GoalMode.COLLISION_RECIPE) {
            currentSlot = list.isEmpty() ? 0 : Math.floorMod(selectedRecipeIndex, list.size());
        } else {
            int spIdx = specials.indexOf(goalMode);
            currentSlot = list.size() + Math.max(0, spIdx);
        }
        int next = Math.floorMod(currentSlot + delta, totalSlots);
        if (next < list.size()) {
            goalMode = AcceleratorDesigner.GoalMode.COLLISION_RECIPE;
            selectedRecipeIndex = next;
            selectedRecipeId = list.get(next).recipeId();
            if (injectionMode == AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH) {
                injectionMode = AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER;
            }
        } else {
            AcceleratorDesigner.GoalMode nextMode = specials.get(next - list.size());
            goalMode = nextMode;
            if (nextMode == AcceleratorDesigner.GoalMode.BLACK_HOLE) {
                injectionMode = AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH;
            } else if (nextMode == AcceleratorDesigner.GoalMode.NETHER_PORTAL
                    || nextMode == AcceleratorDesigner.GoalMode.END_PORTAL) {
                if (injectionMode == AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH
                        || injectionMode == AcceleratorSimulation.InjectionMode.SINGLE_BEAM_LOOP) {
                    injectionMode = AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER;
                }
            }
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
        previewPanX = 0f;
        previewPanZ = 0f;
        markModified();
    }

    public void clearLayout() {
        pushUndo();
        layout.clear();
        previewPanX = 0f;
        previewPanZ = 0f;
        markModified();
    }

    public void loadBlueprint(String name, AcceleratorLayout loaded) {
        if (loaded == null) return;
        pushUndo();
        layout.replaceWith(loaded);
        blueprintName = name == null ? "" : name;
        autoNamedBlueprint = false;
        panX = 0f;
        panZ = 0f;
        gridZoom = 1.0f;
        resetPreviewView();
        initializedStarter = true;
        markModified();
    }

    public void resetPreviewView() {
        previewOrientation.set(AssemblyPreview.defaultAcceleratorOrientation());
        previewZoom = 1.0f;
        previewPanX = 0f;
        previewPanZ = 0f;
    }

    /** Centers and zooms the 3D preview directly onto a specific 0-based grid cell {@code (cellX, cellZ)}. */
    public void focusPreviewOn(int cellX, int cellZ, float targetZoom) {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (int z = 0; z < layout.length(); z++) {
            for (int x = 0; x < layout.width(); x++) {
                if (layout.get(x, z) != AcceleratorParts.Kind.EMPTY) {
                    if (x < minX) minX = x;
                    if (x + 1 > maxX) maxX = x + 1;
                    if (z < minZ) minZ = z;
                    if (z + 1 > maxZ) maxZ = z + 1;
                }
            }
        }
        if (minX == Integer.MAX_VALUE) {
            minX = 0;
            maxX = Math.max(1, layout.width());
            minZ = 0;
            maxZ = Math.max(1, layout.length());
        }
        float baseCx = (minX + maxX) * 0.5f;
        float baseCz = (minZ + maxZ) * 0.5f;
        float halfW = Math.max(1f, (maxX - minX) * 0.5f);
        float halfL = Math.max(1f, (maxZ - minZ) * 0.5f);
        previewPanX = Math.clamp((cellX + 0.5f) - baseCx, -halfW, halfW);
        previewPanZ = Math.clamp((cellZ + 0.5f) - baseCz, -halfL, halfL);
        previewZoom = AssemblyPreview.clampAcceleratorZoom(targetZoom);
    }

    public void markModified() {
        revision++;
        designStatus = null;
        designStatusWarning = false;
        lastDesignResult = null;
        playbackFrameIndex = 0;
        resimulate();
    }

    public void resimulate() {
        if (layout.trackBlocks() == 0) {
            simulation = null;
            return;
        }
        int target = effectiveTargetSpeed();
        boolean usesSensorTrigger = layout.count(AcceleratorParts.Kind.SENSOR) > 0
                && (injectionMode == AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER
                || (injectionMode == AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH
                && switchOverride == AcceleratorSimulation.SwitchOverride.AUTO_AT_TARGET));
        int extraDelayTicks = 0;
        AcceleratorConfig cfg = ClientRuntimeConfig.acceleratorConfig();
        if (usesSensorTrigger && target > AcceleratorConfig.minSpeedForComparator(15)) {
            extraDelayTicks = layout.hasRedstone()
                    ? AcceleratorSimulation.extraRepeaterDelayGameTicks(layout, target)
                    : AcceleratorSimulation.estimatePost15kExtraGameTicks(layout, cfg, target);
        }
        int redstoneDelay = usesSensorTrigger ? AcceleratorSimulation.DEFAULT_REDSTONE_DELAY_TICKS + extraDelayTicks : 0;
        var params = new AcceleratorSimulation.SimParams(
                target, injectionMode, switchOverride, fullSpeedPerBeam, 16_000, maxSimLaps,
                redstoneDelay, usesSensorTrigger);
        simulation = AcceleratorSimulation.simulate(layout, cfg, params);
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
                applyCompletedDesign(request, result, error);
            });
        });
    }

    private void applyCompletedDesign(AcceleratorDesigner.Request request,
                                      AcceleratorDesigner.Result result,
                                      Throwable error) {
        if (error != null || result == null || result.layout() == null) {
            simulation = null;
            designStatus = Component.translatable("gui.just_enough_oritech.accel.design_unmet");
            designStatusWarning = true;
            lastDesignResult = null;
            return;
        }
        pushUndo();
        layout.replaceWith(result.layout());
        simulation = result.simulation();
        lastDesignResult = result;
        revision++;
        panX = 0f;
        panZ = 0f;
        gridZoom = 1.0f;
        resetPreviewView();
        playbackFrameIndex = 0;
        playing = true;
        if (autoNamedBlueprint || blueprintName == null || blueprintName.isBlank()) {
            String unit = request.goalMode().isCollisionGoal() ? "J" : "m/s";
            blueprintName = request.targetValue() + unit + " " + result.layout().width() + "x" + result.layout().length();
            autoNamedBlueprint = true;
        }
        if (result.timeLimitMissed()) {
            String reqSec = String.format(java.util.Locale.ROOT, "%.1f", result.requestedMaxTicks() / 20.0);
            String gotSec = String.format(java.util.Locale.ROOT, "%.1f", result.simulation().secondsElapsed());
            designStatus = Component.translatable("gui.just_enough_oritech.accel.design_time_impossible", reqSec, gotSec);
            designStatusWarning = true;
        } else {
            designStatus = Component.translatable(result.statusKey(),
                    result.layout().width(), result.layout().length(), result.motorCount());
            designStatusWarning = !result.exactConstraintsMet();
        }
    }

    public void cancelAutoDesign() {
        designGeneration++;
        if (designCancelled != null) designCancelled.set(true);
        designing = false;
    }
}
