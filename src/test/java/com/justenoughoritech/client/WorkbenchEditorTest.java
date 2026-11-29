package com.justenoughoritech.client;

import com.justenoughoritech.sim.ReactorDesigner;
import com.justenoughoritech.sim.ReactorLayout;
import com.justenoughoritech.sim.ReactorParts;
import com.justenoughoritech.sim.ReactorSimulation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkbenchEditorTest {
    private static final ReactorParts.Part ROD =
            new ReactorParts.Part("test:rod", "Rod", null, ReactorParts.Kind.ROD, 1, 1);
    private static final ReactorParts.Part VENT =
            new ReactorParts.Part("test:vent", "Vent", null, ReactorParts.Kind.VENT, 0, 0);
    private static final ReactorParts.Part UNKNOWN =
            new ReactorParts.Part("test:unknown", "Unknown", null, ReactorParts.Kind.PIPE, 0, 0);

    @BeforeEach
    @AfterEach
    void resetWorkbench() {
        var wb = Workbench.INSTANCE;
        wb.layout.resize(3, 3, 64);
        wb.layout.setHeight(3, 64);
        wb.layout.setEnergyPorts(1);
        wb.layout.clear();
        wb.parts = List.of(ReactorParts.Part.EMPTY);
        wb.partsLoaded = false;
        wb.selectedPart = 0;
        wb.symmetry = Workbench.Symmetry.OFF;
        wb.clearHistory();
        wb.clearClipboard();
        wb.edited();
    }

    private static Set<String> coordSet(List<int[]> coords) {
        return coords.stream().map(c -> c[0] + "," + c[1]).collect(Collectors.toSet());
    }

    @Test
    void mirrorCoordsHandlesAllModesOddEvenAndDeduplicatesCenter() {
        // OFF and null return only the original cell.
        assertEquals(Set.of("1,2"), coordSet(Workbench.mirrorCoords(1, 2, 5, 5, Workbench.Symmetry.OFF)));
        assertEquals(1, Workbench.mirrorCoords(1, 2, 5, 5, null).size());

        // Odd 5x5 grid: X mirrors x -> 4-x, Z mirrors z -> 4-z, QUAD gives all 4 quadrants.
        assertEquals(Set.of("1,2", "3,2"), coordSet(Workbench.mirrorCoords(1, 2, 5, 5, Workbench.Symmetry.X)));
        assertEquals(Set.of("1,0", "1,4"), coordSet(Workbench.mirrorCoords(1, 0, 5, 5, Workbench.Symmetry.Z)));
        var quad = Workbench.mirrorCoords(0, 1, 5, 5, Workbench.Symmetry.QUAD);
        assertEquals(4, quad.size());
        assertEquals(Set.of("0,1", "4,1", "0,3", "4,3"), coordSet(quad));

        // Center cell and axes on odd grid must deduplicate cleanly.
        var centerQuad = Workbench.mirrorCoords(2, 2, 5, 5, Workbench.Symmetry.QUAD);
        assertEquals(1, centerQuad.size());
        assertEquals(Set.of("2,2"), coordSet(centerQuad));
        assertEquals(1, Workbench.mirrorCoords(2, 0, 5, 5, Workbench.Symmetry.X).size());
        assertEquals(1, Workbench.mirrorCoords(0, 2, 5, 5, Workbench.Symmetry.Z).size());

        var axisXQuad = Workbench.mirrorCoords(2, 0, 5, 5, Workbench.Symmetry.QUAD);
        assertEquals(2, axisXQuad.size());
        assertEquals(Set.of("2,0", "2,4"), coordSet(axisXQuad));
        var axisZQuad = Workbench.mirrorCoords(0, 2, 5, 5, Workbench.Symmetry.QUAD);
        assertEquals(2, axisZQuad.size());
        assertEquals(Set.of("0,2", "4,2"), coordSet(axisZQuad));

        // Even 4x4 grid has no single center cell; inner cell (1,1) expands to all 4 center cells.
        assertEquals(Set.of("1,0", "2,0"), coordSet(Workbench.mirrorCoords(1, 0, 4, 4, Workbench.Symmetry.X)));
        assertEquals(Set.of("0,1", "0,2"), coordSet(Workbench.mirrorCoords(0, 1, 4, 4, Workbench.Symmetry.Z)));
        var evenQuad = Workbench.mirrorCoords(1, 1, 4, 4, Workbench.Symmetry.QUAD);
        assertEquals(4, evenQuad.size());
        assertEquals(Set.of("1,1", "2,1", "1,2", "2,2"), coordSet(evenQuad));

        // 1x1 and out-of-bounds guards.
        assertEquals(1, Workbench.mirrorCoords(0, 0, 1, 1, Workbench.Symmetry.QUAD).size());
        assertTrue(Workbench.mirrorCoords(-1, 0, 5, 5, Workbench.Symmetry.QUAD).isEmpty());
        assertTrue(Workbench.mirrorCoords(5, 0, 5, 5, Workbench.Symmetry.QUAD).isEmpty());
        assertTrue(Workbench.mirrorCoords(0, 0, 0, 5, Workbench.Symmetry.QUAD).isEmpty());
    }

    @Test
    void cycleSymmetryCyclesThroughAllModes() {
        var wb = Workbench.INSTANCE;
        assertEquals(Workbench.Symmetry.OFF, wb.symmetry);
        wb.cycleSymmetry();
        assertEquals(Workbench.Symmetry.X, wb.symmetry);
        wb.cycleSymmetry();
        assertEquals(Workbench.Symmetry.Z, wb.symmetry);
        wb.cycleSymmetry();
        assertEquals(Workbench.Symmetry.QUAD, wb.symmetry);
        wb.cycleSymmetry();
        assertEquals(Workbench.Symmetry.OFF, wb.symmetry);
    }

    @Test
    void undoAndRedoRestoreSnapshotsAndClearRedoOnNewEdit() {
        var wb = Workbench.INSTANCE;
        assertFalse(wb.undo());
        assertFalse(wb.redo());

        // Step 1: place rod at (1, 1).
        wb.recordUndo();
        wb.layout.set(1, 1, ROD);
        wb.edited();

        // Step 2: resize to 5x4x6, 3 ports, place vent at (4, 3).
        wb.recordUndo();
        wb.layout.resize(5, 4, 64);
        wb.layout.setHeight(6, 64);
        wb.layout.setEnergyPorts(3);
        wb.layout.set(4, 3, VENT);
        wb.edited();

        int revBeforeUndo = wb.revision();
        assertTrue(wb.undo());
        assertEquals(revBeforeUndo + 1, wb.revision());
        assertEquals(3, wb.layout.width());
        assertEquals(3, wb.layout.length());
        assertEquals(3, wb.layout.height());
        assertEquals(1, wb.layout.energyPorts());
        assertEquals(ROD, wb.layout.get(1, 1));

        assertTrue(wb.undo());
        assertEquals(ReactorParts.Part.EMPTY, wb.layout.get(1, 1));
        assertFalse(wb.undo());

        // Redo restores both steps in order.
        assertTrue(wb.redo());
        assertEquals(ROD, wb.layout.get(1, 1));
        assertEquals(3, wb.layout.width());

        assertTrue(wb.redo());
        assertEquals(5, wb.layout.width());
        assertEquals(4, wb.layout.length());
        assertEquals(6, wb.layout.height());
        assertEquals(3, wb.layout.energyPorts());
        assertEquals(VENT, wb.layout.get(4, 3));
        assertFalse(wb.redo());

        // Undo once, then make a new edit -> redo stack must be cleared.
        assertTrue(wb.undo());
        wb.recordUndo();
        wb.layout.set(0, 0, VENT);
        wb.edited();
        assertFalse(wb.redo());
        assertTrue(wb.undo());
        assertEquals(ReactorParts.Part.EMPTY, wb.layout.get(0, 0));
        assertEquals(ROD, wb.layout.get(1, 1));

        // loadBlueprint and applyDesign also record undo snapshots.
        var next = new ReactorLayout();
        next.resize(2, 2, 64);
        next.set(0, 0, ROD);
        wb.loadBlueprint("Test", next);
        assertEquals(2, wb.layout.width());
        assertTrue(wb.undo());
        assertEquals(3, wb.layout.width());

        var design = new ReactorDesigner.Design(next, 1000, 100, 1,
                ReactorSimulation.Status.STEADY, 1, 100, 1, 0.0, new int[16]);
        wb.applyDesign(design, 1000);
        assertEquals(2, wb.layout.width());
        assertTrue(wb.undo());
        assertEquals(3, wb.layout.width());
    }

    @Test
    void undoHistoryIsBoundedAt32Snapshots() {
        var wb = Workbench.INSTANCE;
        wb.layout.resize(5, 5, 64);
        wb.layout.setHeight(5, 64);
        wb.layout.setEnergyPorts(1);
        wb.clearHistory();

        int totalEdits = Workbench.MAX_HISTORY + 8;
        for (int i = 1; i <= totalEdits; i++) {
            wb.recordUndo();
            wb.layout.setEnergyPorts(i + 1);
            wb.edited();
        }
        assertEquals(totalEdits + 1, wb.layout.energyPorts());

        int undone = 0;
        while (wb.undo()) undone++;
        assertEquals(Workbench.MAX_HISTORY, undone);
        // Oldest retained snapshot is after 8 edits (energyPorts == 9).
        assertEquals(9, wb.layout.energyPorts());

        int redone = 0;
        while (wb.redo()) redone++;
        assertEquals(Workbench.MAX_HISTORY, redone);
        assertEquals(totalEdits + 1, wb.layout.energyPorts());
    }

    @Test
    void selectPartMatchesByIdAndEmptyAndLeavesSelectionUnchangedWhenUnknown() {
        var wb = Workbench.INSTANCE;
        wb.parts = List.of(ReactorParts.Part.EMPTY, ROD, VENT);
        wb.selectedPart = 0;

        assertTrue(wb.selectPart(VENT));
        assertEquals(2, wb.selectedPart);
        assertEquals(VENT, wb.selected());

        // Match by id even if Part instance differs.
        var rodCopy = new ReactorParts.Part("test:rod", "Rod Copy", null, ReactorParts.Kind.ROD, 1, 1);
        assertTrue(wb.selectPart(rodCopy));
        assertEquals(1, wb.selectedPart);
        assertEquals(ROD, wb.selected());

        // Unknown part returns false and preserves current selection.
        assertFalse(wb.selectPart(UNKNOWN));
        assertEquals(1, wb.selectedPart);
        assertEquals(ROD, wb.selected());

        // EMPTY and null both select Part.EMPTY.
        assertTrue(wb.selectPart(ReactorParts.Part.EMPTY));
        assertEquals(0, wb.selectedPart);
        assertEquals(ReactorParts.Part.EMPTY, wb.selected());

        wb.selectedPart = 2;
        assertTrue(wb.selectPart(null));
        assertEquals(0, wb.selectedPart);
    }

    @Test
    void copyAndPasteStampTileSymmetryUndoAndCleanup() {
        var wb = Workbench.INSTANCE;
        wb.parts = List.of(ReactorParts.Part.EMPTY, ROD, VENT);
        wb.layout.resize(5, 5, 64);
        wb.layout.clear();
        wb.clearHistory();

        // No clipboard yet -> paste does nothing.
        assertFalse(wb.pasteRegion(0, 0, 0, 0));

        // Build a 2x2 asymmetric block pattern at (0,0)..(1,1): [ROD, VENT / EMPTY, ROD].
        wb.layout.set(0, 0, ROD);
        wb.layout.set(1, 0, VENT);
        wb.layout.set(1, 1, ROD);

        assertTrue(wb.copyRegion(1, 1, 0, 0)); // Reversed coordinates normalize cleanly.
        assertNotNull(wb.clipboard);
        assertEquals(2, wb.clipboard.width());
        assertEquals(2, wb.clipboard.length());
        assertEquals(ROD, wb.clipboard.get(0, 0));
        assertEquals(VENT, wb.clipboard.get(1, 0));
        assertEquals(ReactorParts.Part.EMPTY, wb.clipboard.get(0, 1));
        assertEquals(ROD, wb.clipboard.get(1, 1));

        // Single-cell stamp at (2, 0) writes the full 2x2 pattern; repeating at same spot is a no-op.
        assertTrue(wb.pasteRegion(2, 0, 2, 0));
        assertEquals(ROD, wb.layout.get(2, 0));
        assertEquals(VENT, wb.layout.get(3, 0));
        assertEquals(ReactorParts.Part.EMPTY, wb.layout.get(2, 1));
        assertEquals(ROD, wb.layout.get(3, 1));
        assertFalse(wb.pasteRegion(2, 0, 2, 0));

        // Single-cell stamp at edge (4, 4) clips cleanly to in-bounds cell (4, 4).
        assertTrue(wb.pasteRegion(4, 4, 4, 4));
        assertEquals(ROD, wb.layout.get(4, 4));

        // Drag-rectangle tiling across (0, 2)..(3, 4) repeats the 2x2 pattern modulo 2x2.
        assertTrue(wb.pasteRegion(0, 2, 3, 4));
        assertEquals(ROD, wb.layout.get(0, 2));
        assertEquals(VENT, wb.layout.get(1, 2));
        assertEquals(ROD, wb.layout.get(2, 2));
        assertEquals(VENT, wb.layout.get(3, 2));
        assertEquals(ReactorParts.Part.EMPTY, wb.layout.get(0, 3));
        assertEquals(ROD, wb.layout.get(3, 3));
        assertEquals(ROD, wb.layout.get(0, 4));
        assertEquals(VENT, wb.layout.get(3, 4));

        // Single Undo reverts the entire tiled paste atomically.
        assertTrue(wb.undo());
        assertEquals(ReactorParts.Part.EMPTY, wb.layout.get(0, 2));
        assertEquals(ReactorParts.Part.EMPTY, wb.layout.get(3, 4));
        assertEquals(ROD, wb.layout.get(4, 4));

        // Paste respects active symmetry mode (X mirror).
        wb.layout.clear();
        wb.symmetry = Workbench.Symmetry.X;
        assertTrue(wb.pasteRegion(0, 0, 0, 0));
        assertEquals(ROD, wb.layout.get(0, 0));
        assertEquals(VENT, wb.layout.get(1, 0));
        assertEquals(ROD, wb.layout.get(4, 0));
        assertEquals(VENT, wb.layout.get(3, 0));
        assertEquals(ROD, wb.layout.get(1, 1));
        assertEquals(ROD, wb.layout.get(3, 1));

        // Switching parts exits paste mode without wiping clipboard; server invalidation clears both.
        wb.pasteMode = true;
        wb.cyclePart(1);
        assertFalse(wb.pasteMode);
        assertNotNull(wb.clipboard);

        wb.pasteMode = true;
        assertTrue(wb.selectPart(VENT));
        assertFalse(wb.pasteMode);
        assertNotNull(wb.clipboard);

        wb.pasteMode = true;
        wb.invalidateServerState();
        assertFalse(wb.pasteMode);
        assertNull(wb.clipboard);
    }
}
