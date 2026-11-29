package com.justenoughoritech.printer;

import com.justenoughoritech.client.ProjectionController;
import com.justenoughoritech.sim.ReactorConfig;
import com.justenoughoritech.sim.ReactorInputs;
import com.justenoughoritech.sim.ReactorLayout;
import com.justenoughoritech.sim.ReactorParts;
import com.justenoughoritech.sim.ReactorSimulation;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BlueprintUseAndSliceTest {
    private static ReactorParts.Part part(String id, ReactorParts.Kind kind, int rods, int pulses) {
        return new ReactorParts.Part(id, id, null, kind, rods, pulses);
    }

    private static final ReactorParts.Part SINGLE = part("oritech:reactor_rod", ReactorParts.Kind.ROD, 1, 1);
    private static final ReactorParts.Part DOUBLE = part("oritech:reactor_double_rod", ReactorParts.Kind.ROD, 2, 4);
    private static final ReactorParts.Part QUAD = part("oritech:reactor_quad_rod", ReactorParts.Kind.ROD, 4, 12);
    private static final ReactorParts.Part REFLECTOR = part("oritech:reactor_neutron_reflector", ReactorParts.Kind.REFLECTOR, 0, 0);
    private static final ReactorParts.Part VENT = part("oritech:reactor_heat_vent", ReactorParts.Kind.VENT, 0, 0);
    private static final ReactorParts.Part ABSORBER = part("oritech:reactor_heat_absorber", ReactorParts.Kind.ABSORBER, 0, 0);

    @Test
    void clampSliceEnforcesZeroToMaxLayerBounds() {
        assertEquals(0, ProjectionController.clampSlice(-5, 4));
        assertEquals(0, ProjectionController.clampSlice(0, 4));
        assertEquals(2, ProjectionController.clampSlice(2, 4));
        assertEquals(4, ProjectionController.clampSlice(4, 4));
        assertEquals(4, ProjectionController.clampSlice(9, 4));
        assertEquals(0, ProjectionController.clampSlice(3, 0));
        assertEquals(0, ProjectionController.clampSlice(3, -2));
    }

    @Test
    void nextIncompleteLayerStaysAdvancesWrapsAndHandlesAllComplete() {
        // Stays on current layer if still incomplete
        assertEquals(1, ProjectionController.nextIncompleteLayer(1, 5, y -> Set.of(1, 3).contains(y)));

        // Snaps from 0 to lowest incomplete layer on toggle ON
        assertEquals(2, ProjectionController.nextIncompleteLayer(0, 5, y -> Set.of(2, 4).contains(y)));

        // Auto-advances upward to next incomplete layer when current layer finishes
        assertEquals(4, ProjectionController.nextIncompleteLayer(2, 5, y -> Set.of(0, 4).contains(y)));

        // Wraps around to lower incomplete layer if all higher layers are already complete
        assertEquals(1, ProjectionController.nextIncompleteLayer(4, 5, y -> Set.of(1, 2).contains(y)));

        // Stays on clamped current layer when every layer is complete
        assertEquals(3, ProjectionController.nextIncompleteLayer(3, 5, y -> false));
        assertEquals(5, ProjectionController.nextIncompleteLayer(9, 5, y -> false));
        assertEquals(0, ProjectionController.nextIncompleteLayer(-2, 5, y -> false));

        // Null predicate / non-positive maxLayer are safe
        assertEquals(2, ProjectionController.nextIncompleteLayer(2, 5, null));
        assertEquals(0, ProjectionController.nextIncompleteLayer(2, 0, y -> true));
    }

    @Test
    void totalBlocksMatchesBlockCountsSumAndPrinterLayoutFallback() {
        assertEquals(0L, ReactorBlueprintItem.Stats.totalBlocks((ReactorLayout) null));
        assertEquals(0L, ReactorBlueprintItem.Stats.totalBlocks((PrinterLayout) null));

        var layout = new ReactorLayout();
        layout.resize(3, 4, 64);
        layout.setHeight(5, 64);
        layout.setEnergyPorts(4);
        layout.set(0, 0, SINGLE);
        layout.set(1, 0, DOUBLE);
        layout.set(2, 1, VENT);
        layout.set(0, 3, ABSORBER);
        layout.set(1, 2, REFLECTOR);

        // Outer shell: 5*6*7 - 3*4*5 = 210 - 60 = 150. Core: 5 non-empty cells * height 5 = 25. Total = 175.
        assertEquals(175L, ReactorBlueprintItem.Stats.totalBlocks(layout));
        assertEquals(175L, ReactorBlueprintItem.Stats.totalBlocks(PrinterLayout.from(layout)));

        // Minimum 1x1x1 layout with max 3 ports and 1 rod: 3^3 - 1 + 1 = 27 blocks
        var tiny = new ReactorLayout();
        tiny.resize(1, 1, 64);
        tiny.setHeight(1, 64);
        tiny.setEnergyPorts(3);
        tiny.set(0, 0, SINGLE);
        assertEquals(27L, ReactorBlueprintItem.Stats.totalBlocks(tiny));
        assertEquals(27L, ReactorBlueprintItem.Stats.totalBlocks(PrinterLayout.from(tiny)));

        // Invalid PrinterLayout dimensions guard
        assertEquals(0L, ReactorBlueprintItem.Stats.totalBlocks(new PrinterLayout(0, 2, 2, 1, List.of())));
    }

    @Test
    void estimatedRawRfMatchesReactorSimulationPhysicsExactly() {
        assertEquals(0L, ReactorBlueprintItem.Stats.estimatedRawRf(null, 128));

        var layout = new ReactorLayout();
        layout.resize(3, 3, 64);
        layout.setHeight(4, 64);
        layout.setEnergyPorts(2);
        // Layout:
        // [SINGLE] [DOUBLE] [REFLECTOR]
        // [QUAD]   [VENT]   [EMPTY]
        layout.set(0, 0, SINGLE);
        layout.set(1, 0, DOUBLE);
        layout.set(2, 0, REFLECTOR);
        layout.set(0, 1, QUAD);
        layout.set(1, 1, VENT);

        // Pulses per layer:
        // SINGLE(0,0): base 1 + DOUBLE(2) + QUAD(4) = 7
        // DOUBLE(1,0): base 4 + SINGLE(1) + REFLECTOR(own rodCount 2) = 7
        // QUAD(0,1):   base 12 + SINGLE(1) = 13
        // Total pulses/layer = 27 -> at rfPerPulse=128, height=4 -> 27 * 128 * 4 = 13_824 RF/t
        assertEquals(13_824L, ReactorBlueprintItem.Stats.estimatedRawRf(layout, 128));
        assertEquals(0L, ReactorBlueprintItem.Stats.estimatedRawRf(layout, 0));
        assertEquals(0L, ReactorBlueprintItem.Stats.estimatedRawRf(layout, -10));

        // Cross-check exact equality against ReactorSimulation.generation() for both default & FTB rfPerPulse
        for (int rfPerPulse : new int[]{128, 38}) {
            var cfg = new ReactorConfig(64, rfPerPulse, 16, 4, 100, 2000, 600, 25_000, false, 2400);
            var sim = new ReactorSimulation(layout, cfg,
                    new ReactorInputs.Fuel(ItemStack.EMPTY, 10_000), ItemStack.EMPTY);
            sim.start();
            sim.tick();
            assertEquals(sim.generation(), ReactorBlueprintItem.Stats.estimatedRawRf(layout, rfPerPulse),
                    "estimatedRawRf must match ReactorSimulation.generation() for rfPerPulse=" + rfPerPulse);
        }
    }
}
