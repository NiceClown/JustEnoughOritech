package com.justenoughoritech.client;

import com.justenoughoritech.sim.ReactorLayout;
import com.justenoughoritech.sim.ReactorParts;
import com.justenoughoritech.sim.ReactorInputs;
import com.justenoughoritech.sim.ReactorSimulation;
import com.justenoughoritech.sim.ReactorDesigner;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public final class Workbench {
    public static final Workbench INSTANCE = new Workbench();
    public static final int MAX_HISTORY = 32;
    public enum Symmetry { OFF, X, Z, QUAD }
    public record Pattern(int width, int length, ReactorParts.Part[] cells) {
        public ReactorParts.Part get(int x, int z) { return cells[z * width + x]; }
    }
    private static final ExecutorService AUTO_DESIGN_EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "JustEnoughOritech Auto Design");
        thread.setDaemon(true);
        return thread;
    });
    public final ReactorLayout layout = new ReactorLayout();
    public List<ReactorParts.Part> parts = List.of(ReactorParts.Part.EMPTY);
    public ReactorInputs inputs = new ReactorInputs(List.of(), List.of(), "Waiting for server recipes");
    public int selectedPart;
    public int selectedFuel;
    public int selectedCoolant;
    public int selectedLayer;
    public int gridOffsetX, gridOffsetZ, blockOffset;
    public int cursorX, cursorZ;
    public Symmetry symmetry = Symmetry.OFF;
    public Pattern clipboard;
    public boolean pasteMode;
    public boolean layersMode, running, blocksMode, heatmap3d;
    public boolean showEditArea=true;
    public final org.joml.Quaternionf previewOrientation = AssemblyPreview.defaultOrientation();
    public float previewZoom = 1.0f;
    public String blueprintName = "";
    public ReactorSimulation simulation;
    public String issue;
    public int speed = 1;
    boolean partsLoaded;
    private int revision;
    private final ArrayDeque<ReactorLayout> undoStack = new ArrayDeque<>();
    private final ArrayDeque<ReactorLayout> redoStack = new ArrayDeque<>();
    boolean designing;
    CompletableFuture<ReactorDesigner.Result> autoDesignFuture;
    AtomicBoolean autoDesignCancelled;
    java.util.function.Consumer<ReactorDesigner.Result> autoDesignCallback;
    long autoDesignGeneration;
    public ReactorDesigner.Request lastRequest;
    public net.minecraft.network.chat.Component designStatus;
    public boolean paperStaged;
    public com.justenoughoritech.printer.BlueprintData lastWrittenBlueprint;
    public net.minecraft.network.chat.Component blueprintStatus;
    public boolean blueprintStatusError;
    public int revision() { return revision; }
    public boolean designing() { return designing; }
    private com.justenoughoritech.network.ReactorConfigPayload inputsSnapshot;
    private Workbench() {}

    public void refreshParts() {
        if(partsLoaded)return;
        var found = ReactorParts.discover();
        if (found.size() > 1) { parts = found; partsLoaded=true; }
    }
    public void refreshInputs() {
        refreshInputs(false);
    }
    public void refreshInputs(boolean force) {
        var snapshot=ClientRuntimeConfig.snapshot();
        if(snapshot==null)return;
        // Identity, not equals: every accepted payload is a fresh server snapshot, even when its values repeat.
        if(!force&&snapshot==inputsSnapshot)return;
        inputsSnapshot=snapshot;
        if (!snapshot.compatible()) {
            issue = snapshot.compatibilityIssue();
            inputs = new ReactorInputs(List.of(), List.of(), issue);
            ClientRuntimeConfig.setRuntimeCheck(false, issue);
            return;
        }
        inputs = ReactorInputs.fromServer(snapshot);
        if (inputs.error()!=null && !inputs.error().equals("Waiting for server recipes")) {
            issue=inputs.error();
            ClientRuntimeConfig.setRuntimeCheck(false,issue);
            return;
        }
        var controller=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("oritech","nuclear_reactor_controller"));
        var controllerId=net.minecraft.resources.Identifier.fromNamespaceAndPath("oritech","nuclear_reactor_controller");
        if (controller==null || !net.minecraft.core.registries.BuiltInRegistries.BLOCK.containsKey(controllerId)
                || ReactorParts.wall().block()==null || ReactorParts.fuelPort().block()==null
                || ReactorParts.coolantPort().block()==null || ReactorParts.energyPort().block()==null) {
            issue="gui.just_enough_oritech.missing_blocks";
            ClientRuntimeConfig.setRuntimeCheck(false,issue);
            return;
        }
        if (inputs.available()) {
            issue=null;
            ClientRuntimeConfig.setRuntimeCheck(true,null);
        }
    }
    public void resetPreviewView() {
        previewOrientation.set(AssemblyPreview.defaultOrientation());
        previewZoom = 1.0f;
    }

    public ReactorParts.Part selected() {
        return parts.get(Math.floorMod(selectedPart, parts.size()));
    }
    public void cyclePart(int delta) {
        selectedPart = Math.floorMod(selectedPart + delta, parts.size());
        pasteMode = false;
    }

    public boolean selectPart(ReactorParts.Part part) {
        if (parts.isEmpty()) return false;
        boolean empty = part == null || part.kind() == ReactorParts.Kind.EMPTY;
        for (int i = 0; i < parts.size(); i++) {
            var candidate = parts.get(i);
            if (empty ? candidate.kind() == ReactorParts.Kind.EMPTY
                    : candidate.kind() != ReactorParts.Kind.EMPTY && Objects.equals(candidate.id(), part.id())) {
                selectedPart = i;
                pasteMode = false;
                return true;
            }
        }
        return false;
    }

    public void cycleSymmetry() {
        var values = Symmetry.values();
        symmetry = values[(symmetry.ordinal() + 1) % values.length];
    }

    public static List<int[]> mirrorCoords(int x, int z, int width, int length, Symmetry symmetry) {
        if (width <= 0 || length <= 0 || x < 0 || x >= width || z < 0 || z >= length) return List.of();
        Symmetry mode = symmetry == null ? Symmetry.OFF : symmetry;
        if (mode == Symmetry.OFF) return List.of(new int[]{x, z});
        int mx = width - 1 - x;
        int mz = length - 1 - z;
        var out = new ArrayList<int[]>(4);
        out.add(new int[]{x, z});
        if ((mode == Symmetry.X || mode == Symmetry.QUAD) && mx != x) out.add(new int[]{mx, z});
        if ((mode == Symmetry.Z || mode == Symmetry.QUAD) && mz != z) out.add(new int[]{x, mz});
        if (mode == Symmetry.QUAD && mx != x && mz != z) out.add(new int[]{mx, mz});
        return List.copyOf(out);
    }

    public boolean copyRegion(int minX, int minZ, int maxX, int maxZ) {
        int w = layout.width(), l = layout.length();
        if (w <= 0 || l <= 0) return false;
        int x0 = Math.clamp(Math.min(minX, maxX), 0, w - 1);
        int x1 = Math.clamp(Math.max(minX, maxX), 0, w - 1);
        int z0 = Math.clamp(Math.min(minZ, maxZ), 0, l - 1);
        int z1 = Math.clamp(Math.max(minZ, maxZ), 0, l - 1);
        int cw = x1 - x0 + 1, cl = z1 - z0 + 1;
        var copied = new ReactorParts.Part[cw * cl];
        for (int dz = 0; dz < cl; dz++) {
            for (int dx = 0; dx < cw; dx++) {
                copied[dz * cw + dx] = layout.get(x0 + dx, z0 + dz);
            }
        }
        clipboard = new Pattern(cw, cl, copied);
        return true;
    }

    /** Stamp one full copy on a single cell (min==max) or tile across a dragged rectangle, respecting symmetry. */
    public boolean pasteRegion(int minX, int minZ, int maxX, int maxZ) {
        if (clipboard == null) return false;
        int w = layout.width(), l = layout.length();
        if (w <= 0 || l <= 0) return false;
        int x0 = Math.clamp(Math.min(minX, maxX), 0, w - 1);
        int z0 = Math.clamp(Math.min(minZ, maxZ), 0, l - 1);
        boolean single = minX == maxX && minZ == maxZ;
        int x1 = single ? Math.min(w - 1, x0 + clipboard.width() - 1) : Math.clamp(Math.max(minX, maxX), 0, w - 1);
        int z1 = single ? Math.min(l - 1, z0 + clipboard.length() - 1) : Math.clamp(Math.max(minZ, maxZ), 0, l - 1);
        boolean changed = false;
        for (int z = z0; z <= z1; z++) {
            for (int x = x0; x <= x1; x++) {
                var part = clipboard.get((x - x0) % clipboard.width(), (z - z0) % clipboard.length());
                for (int[] pos : mirrorCoords(x, z, w, l, symmetry)) {
                    if (!layout.get(pos[0], pos[1]).equals(part)) {
                        if (!changed) {
                            recordUndo();
                            changed = true;
                        }
                        layout.set(pos[0], pos[1], part);
                    }
                }
            }
        }
        if (changed) edited();
        return changed;
    }

    void clearClipboard() {
        clipboard = null;
        pasteMode = false;
    }

    public void recordUndo() {
        undoStack.push(layout.copy());
        while (undoStack.size() > MAX_HISTORY) undoStack.removeLast();
        redoStack.clear();
    }

    public boolean undo() {
        if (undoStack.isEmpty()) return false;
        redoStack.push(layout.copy());
        while (redoStack.size() > MAX_HISTORY) redoStack.removeLast();
        layout.replaceWith(undoStack.pop());
        edited();
        return true;
    }

    public boolean redo() {
        if (redoStack.isEmpty()) return false;
        undoStack.push(layout.copy());
        while (undoStack.size() > MAX_HISTORY) undoStack.removeLast();
        layout.replaceWith(redoStack.pop());
        edited();
        return true;
    }

    void clearHistory() {
        undoStack.clear();
        redoStack.clear();
    }
    public void start() {
        if (ClientRuntimeConfig.compatibility() == ClientRuntimeConfig.Compatibility.WAITING) return;
        refreshParts();
        refreshInputs(true);
        if (ClientRuntimeConfig.compatibility() == ClientRuntimeConfig.Compatibility.INCOMPATIBLE
                || !inputs.available()) return;
        if (simulation!=null) {
            if(simulation.status()==ReactorSimulation.Status.READY) {
                simulation.start();running=true;issue=null;return;
            }
            setIssue("gui.just_enough_oritech.restart");
            return;
        }
        var errors=layout.validationErrors(ClientRuntimeConfig.config().maxSize());
        if (!errors.isEmpty()) { setIssue(errors.get(0)); return; }
        var fuel=inputs.fuels().get(Math.floorMod(selectedFuel,inputs.fuels().size()));
        var coolant=inputs.coolants().get(Math.floorMod(selectedCoolant,inputs.coolants().size()));
        issue=null;
        simulation = new ReactorSimulation(layout, ClientRuntimeConfig.config(),fuel,coolant);
        simulation.start();
        running = true;
    }
    private void setIssue(String message){
        issue=message;
        var gui=net.minecraft.client.Minecraft.getInstance().gui;
        if(gui!=null)gui.setOverlayMessage(net.minecraft.network.chat.Component.translatable(message),false);
    }
    public void pause() { running = false; if (simulation != null) simulation.pause(); }
    public void reset() {
        running = false;
        simulation = null;
        issue = null;
    }

    /**
     * Drops every piece of state derived from the previous server session. The user's blueprint,
     * editing preferences and remembered request stay intact; results and a running simulation do not.
     */
    public void invalidateServerState() {
        cancelAutoDesign();
        reset();
        inputsSnapshot = null;
        inputs = new ReactorInputs(List.of(), List.of(), "Waiting for server recipes");
        designStatus = null;
        lastWrittenBlueprint = null;
        blueprintStatus = null;
        blueprintStatusError = false;
        clearClipboard();
    }

    public void clearBlueprintStatus() {
        lastWrittenBlueprint = null;
        blueprintStatus = null;
        blueprintStatusError = false;
    }

    public void edited() {
        reset();
        revision++;
        designStatus = null;
        clearBlueprintStatus();
        gridOffsetX = Math.min(gridOffsetX, Math.max(0, layout.width() - 5));
        gridOffsetZ = Math.min(gridOffsetZ, Math.max(0, layout.length() - 5));
        selectedLayer = Math.min(selectedLayer, layout.height() - 1);
        cursorX = Math.min(cursorX, layout.width() - 1);
        cursorZ = Math.min(cursorZ, layout.length() - 1);
    }

    public void autoDesign(ReactorDesigner.Request request,
                           java.util.function.Consumer<ReactorDesigner.Result> onResult) {
        cancelAutoDesign();
        refreshParts();
        refreshInputs();
        if (!inputs.available()
                || ClientRuntimeConfig.compatibility()==ClientRuntimeConfig.Compatibility.INCOMPATIBLE) {
            onResult.accept(null);
            return;
        }
        var client=net.minecraft.client.Minecraft.getInstance();
        var snapshot=ClientRuntimeConfig.snapshot();
        var config=ClientRuntimeConfig.config();
        var size=layout.copy();
        var partsForSearch=parts;
        var fuel=inputs.fuels().get(Math.floorMod(selectedFuel,inputs.fuels().size()));
        var coolant=inputs.coolants().get(Math.floorMod(selectedCoolant,inputs.coolants().size()));
        int expectedRevision=revision;
        var cancelled=new AtomicBoolean();
        long generation=++autoDesignGeneration;
        lastRequest=request;
        designing=true;
        autoDesignCancelled=cancelled;
        autoDesignCallback=onResult;
        var future=CompletableFuture.supplyAsync(() ->
                ReactorDesigner.find(size,config,partsForSearch,fuel,coolant,request,cancelled::get),
                AUTO_DESIGN_EXECUTOR);
        autoDesignFuture=future;
        future.whenComplete((result,error) -> client.execute(() -> {
            if (generation!=autoDesignGeneration || autoDesignCallback!=onResult) return;
            designing=false;
            autoDesignFuture=null;
            autoDesignCancelled=null;
            autoDesignCallback=null;
            onResult.accept(error==null && revision==expectedRevision && ClientRuntimeConfig.snapshot()==snapshot
                    ? result : null);
        }));
    }

    /** Cancel an in-flight auto design, tell its owner the result is gone and ignore any late callback. */
    public void cancelAutoDesign() {
        autoDesignGeneration++;
        var cancelled=autoDesignCancelled;
        if (cancelled!=null) cancelled.set(true);
        var future=autoDesignFuture;
        if (future!=null) future.cancel(true);
        autoDesignFuture=null;
        autoDesignCancelled=null;
        designing=false;
        var owner=autoDesignCallback;
        autoDesignCallback=null;
        if (owner!=null) owner.accept(null);
    }

    public void applyDesign(ReactorDesigner.Design design,long target) {
        recordUndo();
        layout.replaceWith(design.layout());
        edited();
        if (design.dangerous()) {
            designStatus=SimulatorWidget.tr("auto_risky_applied",design.exportRate());
        } else if (target>0 && design.exportRate()<target) {
            designStatus=SimulatorWidget.tr("auto_goal_missed",design.exportRate(),target);
        } else {
            designStatus=SimulatorWidget.tr("auto_found",design.exportRate());
        }
    }

    public void loadBlueprint(String name, ReactorLayout next) {
        if (next == null) return;
        recordUndo();
        layout.replaceWith(next);
        blueprintName = com.justenoughoritech.printer.BlueprintData.sanitizeName(name);
        edited();
    }

    public void tick() {
        if (!running || simulation == null) return;
        for (int i=0;i<speed;i++) simulation.tick();
        if (simulation.status()!=ReactorSimulation.Status.RUNNING) running=false;
    }
}
