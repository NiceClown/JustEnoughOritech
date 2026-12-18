package com.justenoughoritech.client;

import com.justenoughoritech.accel.AcceleratorDesigner;
import com.justenoughoritech.network.ReactorConfigPayload;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class AcceleratorTargetPickerTest {
    private static List<AcceleratorTargetPickerScreen.RowData> sampleModpackRows() {
        var rows = new ArrayList<AcceleratorTargetPickerScreen.RowData>();
        // 150 custom modpack/KubeJS recipes + 4 special speed goals
        for (int i = 0; i < 150; i++) {
            String ns = (i % 3 == 0) ? "kubejs" : "oritech";
            String outId = ns + ":custom_alloy_" + i;
            String inA = "minecraft:iron_ingot";
            String inB = (i == 77) ? "oritech:fluxite" : "minecraft:gold_ingot";
            int joules = 500 + i * 100;
            var rec = new ReactorConfigPayload.CollisionRecipe(
                    ns + ":particle/alloy_" + i,
                    List.of(inA),
                    List.of(inB),
                    outId,
                    1,
                    joules
            );
            String title = "Custom Alloy #" + i;
            String searchKey = (title + " " + outId + " " + rec.recipeId() + " " + inA + " " + inB + " " + joules + " j").toLowerCase();
            rows.add(new AcceleratorTargetPickerScreen.RowData(
                    new AcceleratorTargetPickerScreen.TargetChoice.RecipeChoice(i, rec),
                    outId, 1, title, rec.inputAIds(), rec.inputBIds(), joules, true, searchKey
            ));
        }
        rows.add(special(AcceleratorDesigner.GoalMode.NETHER_PORTAL, 5001, "Nether Portal",
                List.of("minecraft:fire_charge"), true));
        rows.add(special(AcceleratorDesigner.GoalMode.END_PORTAL, 10001, "End Portal",
                List.of("minecraft:ender_pearl"), true));
        rows.add(special(AcceleratorDesigner.GoalMode.BLACK_HOLE, 15001, "Black Hole",
                List.of(), false));
        rows.add(special(AcceleratorDesigner.GoalMode.CUSTOM_SPEED, 2500, "Custom Speed",
                List.of(), false));
        return rows;
    }

    private static AcceleratorTargetPickerScreen.RowData special(
            AcceleratorDesigner.GoalMode mode, int spd, String title, List<String> fixedInputs, boolean isJoules) {
        String inKey = String.join(" ", fixedInputs);
        return new AcceleratorTargetPickerScreen.RowData(
                new AcceleratorTargetPickerScreen.TargetChoice.SpecialChoice(mode, spd),
                "minecraft:obsidian", 1, title, fixedInputs, fixedInputs, spd, isJoules,
                (title + " " + mode.name() + " " + inKey + " " + spd + (isJoules ? " j" : " m/s") + " portal special").toLowerCase()
        );
    }

    @Test
    void handlesLargeModpackRecipeListAndItemsOnlyToggle() {
        var rows = sampleModpackRows();
        assertEquals(154, AcceleratorTargetPickerScreen.filterRows(rows, "", false).size());
        assertEquals(150, AcceleratorTargetPickerScreen.filterRows(rows, "", true).size());
    }

    @Test
    void multiTokenSearchMatchesCustomNamespaceIngredientAndEnergy() {
        var rows = sampleModpackRows();

        // Filter by custom KubeJS namespace
        var kubejsOnly = AcceleratorTargetPickerScreen.filterRows(rows, "kubejs:", false);
        assertEquals(50, kubejsOnly.size());

        // Filter by ingredient + energy
        var fluxite77 = AcceleratorTargetPickerScreen.filterRows(rows, "FLUXITE 8200", true);
        assertEquals(1, fluxite77.size());
        assertEquals("oritech:custom_alloy_77", fluxite77.getFirst().outputId());

        // Filter by portal special target & portal ingredient search
        var portals = AcceleratorTargetPickerScreen.filterRows(rows, "portal", false);
        assertEquals(4, portals.size());
        assertTrue(AcceleratorTargetPickerScreen.filterRows(rows, "portal", true).isEmpty());

        var enderPearlPortal = AcceleratorTargetPickerScreen.filterRows(rows, "ender_pearl", false);
        assertEquals(1, enderPearlPortal.size());
        assertTrue(enderPearlPortal.getFirst().isJoules());
        assertEquals(List.of("minecraft:ender_pearl"), enderPearlPortal.getFirst().inputAIds());
    }
}
