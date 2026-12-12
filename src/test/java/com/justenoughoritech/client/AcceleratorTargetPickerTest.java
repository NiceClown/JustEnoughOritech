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
        rows.add(special(AcceleratorDesigner.GoalMode.NETHER_PORTAL, 5000, "Nether Portal"));
        rows.add(special(AcceleratorDesigner.GoalMode.END_PORTAL, 10000, "End Portal"));
        rows.add(special(AcceleratorDesigner.GoalMode.BLACK_HOLE, 15000, "Black Hole"));
        rows.add(special(AcceleratorDesigner.GoalMode.CUSTOM_SPEED, 2500, "Custom Speed"));
        return rows;
    }

    private static AcceleratorTargetPickerScreen.RowData special(AcceleratorDesigner.GoalMode mode, int spd, String title) {
        return new AcceleratorTargetPickerScreen.RowData(
                new AcceleratorTargetPickerScreen.TargetChoice.SpecialChoice(mode, spd),
                "minecraft:obsidian", 1, title, List.of(), List.of(), spd, false,
                (title + " " + mode.name() + " " + spd + " m/s portal special").toLowerCase()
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

        // Filter by portal special target
        var portals = AcceleratorTargetPickerScreen.filterRows(rows, "portal", false);
        assertEquals(4, portals.size());
        assertTrue(AcceleratorTargetPickerScreen.filterRows(rows, "portal", true).isEmpty());
    }
}
