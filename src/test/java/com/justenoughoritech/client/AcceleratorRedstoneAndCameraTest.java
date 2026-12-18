package com.justenoughoritech.client;

import com.google.gson.JsonParser;
import com.justenoughoritech.accel.AcceleratorConfig;
import com.justenoughoritech.accel.AcceleratorDesigner;
import com.justenoughoritech.accel.AcceleratorLayout;
import com.justenoughoritech.accel.AcceleratorParts;
import com.justenoughoritech.accel.AcceleratorRedstoneGuide;
import com.justenoughoritech.accel.AcceleratorSimulation;
import com.justenoughoritech.network.ReactorConfigPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

class AcceleratorRedstoneAndCameraTest {

    @Test
    void guaranteedTriggerComparatorNeverTriggersEarlyAcrossAllThresholds() {
        // Level 14 covers 10001..15000 -> guaranteeing >= 15000 REQUIRES Level 15!
        assertEquals(15, AcceleratorConfig.guaranteedTriggerComparator(15_000));
        assertEquals(14, AcceleratorConfig.guaranteedTriggerComparator(10_000));
        assertEquals(12, AcceleratorConfig.guaranteedTriggerComparator(5_000));
        assertEquals(11, AcceleratorConfig.guaranteedTriggerComparator(2_500));
        assertEquals(10, AcceleratorConfig.guaranteedTriggerComparator(1_000));
        assertEquals(8, AcceleratorConfig.guaranteedTriggerComparator(500));
        assertEquals(1, AcceleratorConfig.guaranteedTriggerComparator(1));
        assertEquals(1, AcceleratorConfig.guaranteedTriggerComparator(0));
        assertEquals(15, AcceleratorConfig.guaranteedTriggerComparator(25_000));

        // Every threshold level L (1..15) must have minSpeed >= 1 and strictly increasing bounds
        int prevMin = 0;
        for (int lvl = 1; lvl <= 15; lvl++) {
            int min = AcceleratorConfig.minSpeedForComparator(lvl);
            int max = AcceleratorConfig.maxSpeedForComparator(lvl);
            assertTrue(min > prevMin, "Min speed must strictly increase at level " + lvl);
            assertTrue(max >= min, "Max speed must be >= min speed at level " + lvl);
            assertEquals(lvl, AcceleratorConfig.sensorComparatorOutput(min),
                    "minSpeedForComparator(" + lvl + ") must map back to level " + lvl);
            if (max < Integer.MAX_VALUE) {
                assertEquals(lvl, AcceleratorConfig.sensorComparatorOutput(max));
                assertEquals(lvl + 1, AcceleratorConfig.sensorComparatorOutput(max + 1));
            }
            prevMin = min;
        }
    }

    @Test
    void redstoneGuideAnalyzesDelayedColliderSwitchEjectorAndEdgeCases() {
        // 15,000 J Delayed Collider -> Level 15, Redstone Block direct, 15 dust, continuous motor power flagged
        var colliderRes = AcceleratorDesigner.design(
                new AcceleratorDesigner.Request(
                        AcceleratorDesigner.GoalMode.COLLISION_RECIPE, 15_000,
                        AcceleratorDesigner.InjectionPlan.AUTO_DELAYED,
                        0, 0, 0, 41, AcceleratorDesigner.Priority.COMPACT, true, true),
                AcceleratorConfig.DEFAULT);
        assertEquals(15, colliderRes.simulation().targetSensorComparator(),
                "Simulation targetSensorComparator must match guaranteed trigger Lv.15 for 15000 J");
        var g15 = AcceleratorRedstoneGuide.analyze(
                colliderRes.layout(), colliderRes.simulation(),
                AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER, 15_000, true, AcceleratorConfig.DEFAULT);
        assertEquals(AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER, g15.effectiveMode());
        assertTrue(g15.hasController1());
        assertTrue(g15.hasController2());
        assertTrue(g15.hasSensor());
        assertFalse(g15.hasSwitchRing());
        assertTrue(g15.usesSpeedTrigger());
        assertEquals(15, g15.triggerComparatorLevel());
        assertEquals(15_001, g15.triggerMinSpeed());
        assertEquals(14, g15.directComparatorLevel());
        assertEquals(15, g15.dustCountBeforeRepeater());
        assertTrue(g15.canUseRedstoneBlockDirect());
        assertFalse(g15.needsPostMaxDelay());
        assertTrue(g15.needsContinuousMotorPower(), "15000 J exceeds 5M internal buffer per motor");

        // 5,000 m/s Switch Ejector -> Level 12, 12 dust, Lectern page 12, Switch Ring present
        var switchRes = AcceleratorDesigner.design(
                AcceleratorDesigner.Request.switchEjector(AcceleratorDesigner.GoalMode.NETHER_PORTAL, 5_000, false),
                AcceleratorConfig.DEFAULT);
        var gSw = AcceleratorRedstoneGuide.analyze(
                switchRes.layout(), switchRes.simulation(),
                AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH, 5_000, false, AcceleratorConfig.DEFAULT);
        assertEquals(AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH, gSw.effectiveMode());
        assertTrue(gSw.hasController1());
        assertFalse(gSw.hasController2());
        assertTrue(gSw.hasSensor());
        assertTrue(gSw.hasSwitchRing());
        assertEquals(12, gSw.triggerComparatorLevel());
        assertEquals(12, gSw.dustCountBeforeRepeater());
        assertEquals(12, gSw.lecternPageOf15());
        assertFalse(gSw.canUseRedstoneBlockDirect());

        // Verify exact vanilla redstone dust attenuation across all 15 trigger levels:
        // Dust #1 gets S, Dust #N gets S - (N - 1); Repeater activates iff S - (N - 1) >= 1.
        for (int targetSpd : new int[]{ 1, 15, 60, 80, 120, 200, 300, 500, 800, 1_000, 2_500, 5_000, 7_500, 10_000, 15_000 }) {
            var g = AcceleratorRedstoneGuide.analyze(
                    colliderRes.layout(), colliderRes.simulation(),
                    AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER, targetSpd, true, AcceleratorConfig.DEFAULT);
            int L = g.triggerComparatorLevel();
            int N = g.dustCountBeforeRepeater();
            int powerAtTrigger = L - (N - 1);
            int powerBelowTrigger = (L - 1) - (N - 1);
            assertTrue(powerAtTrigger >= 1,
                    "Repeater must power ON at trigger level " + L + " with " + N + " dust (got " + powerAtTrigger + ")");
            assertTrue(powerBelowTrigger <= 0,
                    "Repeater must stay OFF at level " + (L - 1) + " with " + N + " dust (got " + powerBelowTrigger + ")");
            // Verify subtract-mode side signal B: max(0, S - B) >= 1 iff S >= L
            int B = g.subtractSideSignal();
            assertTrue(L - B >= 1 && (L - 1) - B <= 0,
                    "Subtract side signal " + B + " must trigger strictly at >= " + L);
        }

        // Prefer cardinal straight-arm sensor over diagonal guide sensors (e.g., maxMotors constrained on D >= 3)
        var diagSensorLayout = new AcceleratorLayout(11, 11);
        diagSensorLayout.set(2, 2, AcceleratorParts.Kind.SENSOR); // diagonal guide (no cardinal track neighbors)
        diagSensorLayout.set(0, 4, AcceleratorParts.Kind.RING);
        diagSensorLayout.set(0, 5, AcceleratorParts.Kind.SENSOR); // straight left-arm sensor (cardinal track neighbors)
        diagSensorLayout.set(0, 6, AcceleratorParts.Kind.RING);
        var gDiag = AcceleratorRedstoneGuide.analyze(
                diagSensorLayout, null,
                AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER, 500, true, AcceleratorConfig.DEFAULT);
        assertTrue(gDiag.hasSensor());
        assertEquals(new BlockPos(0, 0, 5), gDiag.sensorCell(),
                "Redstone guide should prefer the straight left-arm sensor (0,5) over diagonal corner guide sensor (2,2)");

        // Edge case: >15,000 m/s triggers post-max delay notice; empty layout & missing sensor handled cleanly
        var empty = new AcceleratorLayout(9, 9);
        var gEmpty = AcceleratorRedstoneGuide.analyze(
                empty, null, AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER, 20_000, false, AcceleratorConfig.DEFAULT);
        assertFalse(gEmpty.hasController1());
        assertFalse(gEmpty.hasSensor());
        assertTrue(gEmpty.needsPostMaxDelay());
        assertEquals(15, gEmpty.triggerComparatorLevel());

        // World coordinate transformation across all 4 rotations
        BlockPos origin = new BlockPos(100, 64, 200);
        BlockPos cell = new BlockPos(2, 0, 5);
        assertEquals(new BlockPos(102, 64, 205), AcceleratorRedstoneGuide.toWorldPos(cell, origin, Rotation.NONE, 10, 12));
        assertEquals(new BlockPos(106, 64, 202), AcceleratorRedstoneGuide.toWorldPos(cell, origin, Rotation.CLOCKWISE_90, 10, 12));
        assertEquals(new BlockPos(107, 64, 206), AcceleratorRedstoneGuide.toWorldPos(cell, origin, Rotation.CLOCKWISE_180, 10, 12));
        assertEquals(new BlockPos(105, 64, 207), AcceleratorRedstoneGuide.toWorldPos(cell, origin, Rotation.COUNTERCLOCKWISE_90, 10, 12));
    }

    @Test
    void accelerator3dPlanarPanMatchesCursorDirectionAtMultipleCameraAnglesAndClampsBounds() {
        // Default slight-tilt top-down orientation (yaw = 0, pitch = ACCEL_DEFAULT_PITCH):
        // Drag RIGHT (+dx) shifts scene right -> camera center panX decreases!
        // Drag DOWN (+dy) shifts scene down -> camera center panZ decreases!
        var orient0 = AssemblyPreview.defaultAcceleratorOrientation();
        float[] pan = { 0f, 0f };
        AssemblyPreview.panAcceleratorPlane(orient0, 20.0, 0.0, 10.0f, pan, 15f, 15f);
        assertEquals(-2.0f, pan[0], 0.01f, "Dragging right at yaw=0 must decrease panX by dragX/scale");
        assertEquals(0.0f, pan[1], 0.01f);

        pan[0] = 0f; pan[1] = 0f;
        AssemblyPreview.panAcceleratorPlane(orient0, 0.0, 20.0, 10.0f, pan, 15f, 15f);
        assertEquals(0.0f, pan[0], 0.01f);
        assertTrue(pan[1] < -2.0f, "Dragging down at yaw=0 must decrease panZ (accounting for pitch foreshortening)");

        // Rotated 90° clockwise around Y: +Z points screen-right, -X points screen-down
        var orient90 = new Quaternionf().rotateX(AssemblyPreview.ACCEL_DEFAULT_PITCH).rotateY((float) (Math.PI / 2.0)).normalize();
        pan[0] = 0f; pan[1] = 0f;
        AssemblyPreview.panAcceleratorPlane(orient90, 20.0, 0.0, 10.0f, pan, 15f, 15f);
        assertEquals(0.0f, pan[0], 0.02f);
        assertEquals(-2.0f, pan[1], 0.02f, "Dragging right at yaw=90° must shift along Z axis");

        // Clamping prevents losing the accelerator off-screen
        pan[0] = 0f; pan[1] = 0f;
        AssemblyPreview.panAcceleratorPlane(orient0, -10_000.0, -10_000.0, 10.0f, pan, 12f, 14f);
        assertEquals(12.0f, pan[0], 1e-4f);
        assertEquals(14.0f, pan[1], 1e-4f);

        // Near edge-on horizon (pitch = 0) must not produce NaN or Infinity
        var edgeOn = new Quaternionf().rotateX(0.0f).normalize();
        pan[0] = 0f; pan[1] = 0f;
        AssemblyPreview.panAcceleratorPlane(edgeOn, 15.0, 15.0, 10.0f, pan, 12f, 12f);
        assertTrue(Float.isFinite(pan[0]) && Float.isFinite(pan[1]));

        // Workbench focusPreviewOn centers directly on the target cell and zooms cleanly
        var wb = AcceleratorWorkbench.INSTANCE;
        wb.layout.resize(21, 21);
        wb.layout.clear();
        wb.layout.set(0, 0, AcceleratorParts.Kind.RING);
        wb.layout.set(20, 20, AcceleratorParts.Kind.RING);
        wb.layout.set(2, 18, AcceleratorParts.Kind.SENSOR);
        wb.focusPreviewOn(2, 18, 3.4f);
        assertEquals(3.4f, wb.previewZoom, 1e-4f);
        assertEquals(2.5f - 10.5f, wb.previewPanX, 0.01f);
        assertEquals(18.5f - 10.5f, wb.previewPanZ, 0.01f);

        wb.resetPreviewView();
        assertEquals(0f, wb.previewPanX, 1e-4f);
        assertEquals(0f, wb.previewPanZ, 1e-4f);
        assertEquals(1.0f, wb.previewZoom, 1e-4f);
    }

    @Test
    void accelerator3dProjectionIsRightSideUpNorthUpAndCursorLockedInBothAxes() {
        var orient = AssemblyPreview.defaultAcceleratorOrientation();
        float scale = 12f, cx = 17f, cy = 0.5f, cz = 17.5f, vpW = 148f, vpH = 139f;

        // 1. Block top (y=1.0) must be ABOVE floor (y=-0.02) on screen (smaller screenY) AND CLOSER in OpenGL NDC depth (smaller ndcZ)!
        float[] top = AssemblyPreview.projectAcceleratorPoint(orient, scale, 17f, 1.0f, 17.5f, cx, cy, cz, vpW, vpH);
        float[] floor = AssemblyPreview.projectAcceleratorPoint(orient, scale, 17f, -0.02f, 17.5f, cx, cy, cz, vpW, vpH);
        assertTrue(top[1] < floor[1], "Block top must appear ABOVE floor on screen: topY=" + top[1] + ", floorY=" + floor[1]);
        assertTrue(top[2] < floor[2], "Block top must be CLOSER to camera than floor in NDC depth: topZ=" + top[2] + ", floorZ=" + floor[2]);

        // 2. Orientation must match 2D blueprint 1:1: North (-Z) UP, South (+Z) DOWN, East (+X) RIGHT, West (-X) LEFT
        float[] north = AssemblyPreview.projectAcceleratorPoint(orient, scale, 17f, 0.5f, 0.5f, cx, cy, cz, vpW, vpH);
        float[] south = AssemblyPreview.projectAcceleratorPoint(orient, scale, 17f, 0.5f, 34.5f, cx, cy, cz, vpW, vpH);
        float[] west = AssemblyPreview.projectAcceleratorPoint(orient, scale, 0.5f, 0.5f, 17.5f, cx, cy, cz, vpW, vpH);
        float[] east = AssemblyPreview.projectAcceleratorPoint(orient, scale, 33.5f, 0.5f, 17.5f, cx, cy, cz, vpW, vpH);
        assertTrue(north[1] < south[1], "North (C1) must project ABOVE South (C2): northY=" + north[1] + ", southY=" + south[1]);
        assertTrue(east[0] > west[0], "East must project RIGHT of West: eastX=" + east[0] + ", westX=" + west[0]);

        // 3. End-to-end 1:1 cursor-lock verification across yaw=0°, 45°, 90°:
        //    panAcceleratorPlane(dragX, dragY) must shift ANY projected block on screen by exact (+dragX, +dragY) pixels!
        double[][] drags = { { 18.0, 0.0 }, { 0.0, 22.0 }, { -14.0, 19.0 }, { 11.0, -16.0 } };
        float[] yaws = { 0.0f, (float) (Math.PI / 4.0), (float) (Math.PI / 2.0) };
        for (float yaw : yaws) {
            var q = new Quaternionf().rotateX(AssemblyPreview.ACCEL_DEFAULT_PITCH).rotateY(yaw).normalize();
            for (double[] d : drags) {
                float[] before = AssemblyPreview.projectAcceleratorPoint(q, scale, 12f, 0.5f, 9f, cx, cy, cz, vpW, vpH);
                float[] pan = { 0f, 0f };
                AssemblyPreview.panAcceleratorPlane(q, d[0], d[1], scale, pan, 30f, 30f);
                float[] after = AssemblyPreview.projectAcceleratorPoint(q, scale, 12f, 0.5f, 9f, cx + pan[0], cy, cz + pan[1], vpW, vpH);
                assertEquals(d[0], after[0] - before[0], 0.05,
                        "Screen X shift must match dragX at yaw=" + yaw);
                assertEquals(d[1], after[1] - before[1], 0.05,
                        "Screen Y shift must match dragY at yaw=" + yaw + " (no Y-inversion!)");
            }
        }

        // 4. Shift-orbit verification: dragging RIGHT moves front (+Z) point RIGHT; dragging DOWN moves front (+Z) point DOWN
        var qRight = new Quaternionf();
        float[] frontBefore = AssemblyPreview.projectAcceleratorPoint(qRight, scale, cx, cy, cz + 5f, cx, cy, cz, vpW, vpH);
        AssemblyPreview.orbit(qRight, 10.0, 0.0);
        float[] frontAfterRight = AssemblyPreview.projectAcceleratorPoint(qRight, scale, cx, cy, cz + 5f, cx, cy, cz, vpW, vpH);
        assertTrue(frontAfterRight[0] > frontBefore[0], "Orbiting RIGHT must move front face RIGHT on screen");

        var qDown = new Quaternionf();
        AssemblyPreview.orbit(qDown, 0.0, 10.0);
        float[] frontAfterDown = AssemblyPreview.projectAcceleratorPoint(qDown, scale, cx, cy, cz + 5f, cx, cy, cz, vpW, vpH);
        assertTrue(frontAfterDown[1] > frontBefore[1], "Orbiting DOWN must move front face DOWN on screen");
    }

    @Test
    void autoDesignInitialDraftSyncsWithCurrentWorkbenchTargetNotStaleLastRequest() {
        var wb = AcceleratorWorkbench.INSTANCE;
        var origGoal = wb.goalMode;
        int origIdx = wb.selectedRecipeIndex;
        int origCustom = wb.customTargetSpeed;
        var origInject = wb.injectionMode;
        var origReq = wb.lastRequest;
        try {
            var starterRecipe = new ReactorConfigPayload.CollisionRecipe(
                    "oritech:particle/fluxite", List.of("minecraft:amethyst_shard"), List.of("minecraft:redstone"),
                    "oritech:fluxite", 1, 500);
            var netherStarRecipe = new ReactorConfigPayload.CollisionRecipe(
                    "oritech:particle/nether_star", List.of("oritech:heisenberg_compensator"), List.of("oritech:overcharged_crystal"),
                    "minecraft:nether_star", 1, 15_000);
            var payload = new ReactorConfigPayload(
                    "2.0.0-exp17", true, true, 66, 128, 16, 4, 100, 2000, 200, 100,
                    true, 100, List.of(), List.of(), "",
                    true, true, "", AcceleratorConfig.DEFAULT,
                    List.of(starterRecipe, netherStarRecipe));
            ClientRuntimeConfig.accept(payload);

            // Stale lastRequest from previous 500 J starter build with custom constraints
            wb.lastRequest = new AcceleratorDesigner.Request(
                    AcceleratorDesigner.GoalMode.COLLISION_RECIPE, 500,
                    AcceleratorDesigner.InjectionPlan.AUTO_DELAYED,
                    20, 0, 0, 41, AcceleratorDesigner.Priority.COMPACT, true, false);

            // User selects Nether Star (15,000 J) on main screen -> Auto-Design MUST sync to 15,000 J!
            wb.applyTargetChoice(new AcceleratorTargetPickerScreen.TargetChoice.RecipeChoice(1, netherStarRecipe));
            var draftStar = AcceleratorAutoDesignScreen.resolveInitialDraft(wb);
            assertEquals(AcceleratorDesigner.GoalMode.COLLISION_RECIPE, draftStar.goalMode());
            assertEquals(1, draftStar.recipeIndex());
            assertEquals(15_000, draftStar.targetSpeed(),
                    "Target speed must sync with selected Nether Star (15000 J), not stale lastRequest (500 J)");
            assertEquals(AcceleratorDesigner.InjectionPlan.AUTO_DELAYED, draftStar.injectionPlan());
            assertEquals("1", draftStar.timeSecDraft(), "Previous time constraint should still be preserved");
            assertEquals("41", draftStar.maxFootprintDraft(), "Previous footprint preference should still be preserved");
            assertEquals(AcceleratorDesigner.Priority.COMPACT, draftStar.priority());

            // Switching to Black Hole on main screen must sync GoalMode, strict > speed (+1), and Switch Ejector plan
            wb.applyTargetChoice(new AcceleratorTargetPickerScreen.TargetChoice.SpecialChoice(
                    AcceleratorDesigner.GoalMode.BLACK_HOLE, AcceleratorConfig.DEFAULT.requiredBlackHoleSpeed()));
            var draftBh = AcceleratorAutoDesignScreen.resolveInitialDraft(wb);
            assertEquals(AcceleratorDesigner.GoalMode.BLACK_HOLE, draftBh.goalMode());
            assertEquals(AcceleratorConfig.DEFAULT.requiredBlackHoleSpeed(), draftBh.targetSpeed());
            assertEquals(15_001, draftBh.targetSpeed());
            assertEquals(AcceleratorDesigner.InjectionPlan.SWITCH_EJECTOR, draftBh.injectionPlan());

            // End Portal & Nether Portal are 2-controller head-on collisions (AUTO_DELAYED, strict > threshold + 1)
            wb.applyTargetChoice(new AcceleratorTargetPickerScreen.TargetChoice.SpecialChoice(
                    AcceleratorDesigner.GoalMode.END_PORTAL, AcceleratorConfig.DEFAULT.requiredEndPortalEnergy()));
            var draftEnd = AcceleratorAutoDesignScreen.resolveInitialDraft(wb);
            assertEquals(AcceleratorDesigner.GoalMode.END_PORTAL, draftEnd.goalMode());
            assertEquals(10_001, draftEnd.targetSpeed());
            assertEquals(AcceleratorDesigner.InjectionPlan.AUTO_DELAYED, draftEnd.injectionPlan());

            wb.applyTargetChoice(new AcceleratorTargetPickerScreen.TargetChoice.SpecialChoice(
                    AcceleratorDesigner.GoalMode.NETHER_PORTAL, AcceleratorConfig.DEFAULT.requiredNetherPortalEnergy()));
            var draftNether = AcceleratorAutoDesignScreen.resolveInitialDraft(wb);
            assertEquals(AcceleratorDesigner.GoalMode.NETHER_PORTAL, draftNether.goalMode());
            assertEquals(5_001, draftNether.targetSpeed());
            assertEquals(AcceleratorDesigner.InjectionPlan.AUTO_DELAYED, draftNether.injectionPlan());

            // FTB Evolution 2 config override (endPortalRequiredSpeed = 15000 -> 15001 J)
            var ftb2Cfg = new AcceleratorConfig(10, 2.5, 10, 5_000_000L, 5_000, 15_000, 15_000, 1_000_000, 1.0, 50_000, true);
            var ftb2Payload = new ReactorConfigPayload(
                    "2.0.0-exp17", true, true, 14, 38, 16, 4, 100, 4000, 400, 75_000,
                    true, 0, List.of(), List.of(), "",
                    true, true, "", ftb2Cfg,
                    List.of(starterRecipe, netherStarRecipe));
            ClientRuntimeConfig.accept(ftb2Payload);
            wb.applyTargetChoice(new AcceleratorTargetPickerScreen.TargetChoice.SpecialChoice(
                    AcceleratorDesigner.GoalMode.END_PORTAL, ftb2Cfg.requiredEndPortalEnergy()));
            var draftFtbEnd = AcceleratorAutoDesignScreen.resolveInitialDraft(wb);
            assertEquals(15_001, draftFtbEnd.targetSpeed(), "FTB Evolution 2 End Portal requires > 15,000 J (15,001 J)");
            assertEquals(AcceleratorDesigner.InjectionPlan.AUTO_DELAYED, draftFtbEnd.injectionPlan());

            // Live /reload preserves active custom recipeId even when energy & sort index change
            var customBefore = new ReactorConfigPayload.CollisionRecipe(
                    "bhc:blue_heart_oritech", List.of("bhc:yellow_heart_melted"), List.of("bhc:green_heart_melted"),
                    "bhc:blue_heart", 1, 10_000);
            var customAfter = new ReactorConfigPayload.CollisionRecipe(
                    "bhc:blue_heart_oritech", List.of("bhc:yellow_heart_melted"), List.of("bhc:green_heart_melted"),
                    "bhc:blue_heart", 1, 25_000);
            wb.selectedRecipeId = customBefore.recipeId();
            wb.selectedRecipeIndex = 1;
            wb.syncSelectedRecipeAfterReload(List.of(starterRecipe, netherStarRecipe, customAfter));
            assertEquals(2, wb.selectedRecipeIndex, "Reload should relocate custom recipe by recipeId after sort reorder");
            assertEquals("bhc:blue_heart_oritech", wb.selectedRecipeId);

            // Switching to Custom Speed + Simultaneous mode must also sync cleanly
            wb.applyTargetChoice(new AcceleratorTargetPickerScreen.TargetChoice.SpecialChoice(
                    AcceleratorDesigner.GoalMode.CUSTOM_SPEED, 2_500));
            wb.injectionMode = AcceleratorSimulation.InjectionMode.SIMULTANEOUS_COLLIDER;
            var draftCustom = AcceleratorAutoDesignScreen.resolveInitialDraft(wb);
            assertEquals(AcceleratorDesigner.GoalMode.CUSTOM_SPEED, draftCustom.goalMode());
            assertEquals(2_500, draftCustom.targetSpeed());
            assertEquals(AcceleratorDesigner.InjectionPlan.SIMULTANEOUS, draftCustom.injectionPlan());
        } finally {
            ClientRuntimeConfig.reset();
            wb.goalMode = origGoal;
            wb.selectedRecipeIndex = origIdx;
            wb.customTargetSpeed = origCustom;
            wb.injectionMode = origInject;
            wb.lastRequest = origReq;
        }
    }

    @Test
    void accelerator3dTiltShowsSideVolumeAnd2dMotorContrastIsDistinctFromRing() {
        double tiltFromVerticalDeg = 90.0 - Math.toDegrees(AssemblyPreview.ACCEL_DEFAULT_PITCH);
        assertTrue(tiltFromVerticalDeg >= 34.0 && tiltFromVerticalDeg <= 40.0,
                "Default 3D tilt should be ~35-38 deg from vertical for crisp side-face volume (got " + tiltFromVerticalDeg + ")");
        assertTrue(Math.cos(AssemblyPreview.ACCEL_DEFAULT_PITCH) >= 0.57,
                "Vertical side faces must be clearly visible at default tilt");
        assertTrue(Math.sin(AssemblyPreview.ACCEL_DEFAULT_PITCH) >= 0.77,
                "Horizontal ring layout must remain open and legible at default tilt");

        int ring = AcceleratorParts.Kind.RING.color();
        int motor = AcceleratorParts.Kind.MOTOR.color();
        int sw = AcceleratorParts.Kind.SWITCH_RING.color();
        assertTrue(rgbDistance(ring, motor) >= 180.0,
                "Motor 2D color must strongly contrast with cyan Ring color (RGB distance was " + rgbDistance(ring, motor) + ")");
        assertTrue(rgbDistance(motor, sw) >= 140.0,
                "Switch Ring 2D color must strongly contrast with golden Motor color (RGB distance was " + rgbDistance(motor, sw) + ")");
        assertTrue(rgbDistance(ring, sw) >= 180.0,
                "Switch Ring 2D color must strongly contrast with cyan Ring color (RGB distance was " + rgbDistance(ring, sw) + ")");
    }

    @Test
    void redstoneAssistantFilterBannerMatchesActiveMethodAndScrollClampsCleanly() {
        var layout = new AcceleratorLayout(9, 9);
        layout.set(4, 0, AcceleratorParts.Kind.CONTROLLER);
        layout.set(4, 8, AcceleratorParts.Kind.CONTROLLER);
        var loopLayout = new AcceleratorLayout(9, 9);
        var gLoop = AcceleratorRedstoneGuide.analyze(loopLayout, null,
                AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER, 15_000, true, AcceleratorConfig.DEFAULT);
        var g1 = AcceleratorRedstoneGuide.analyze(layout, null,
                AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER, 1, true, AcceleratorConfig.DEFAULT);
        var g8 = AcceleratorRedstoneGuide.analyze(layout, null,
                AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER, 500, true, AcceleratorConfig.DEFAULT);
        var g12 = AcceleratorRedstoneGuide.analyze(layout, null,
                AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH, 5_000, false, AcceleratorConfig.DEFAULT);
        var g15 = AcceleratorRedstoneGuide.analyze(layout, null,
                AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER, 15_000, true, AcceleratorConfig.DEFAULT);

        // Lv.1 always shows direct Repeater regardless of tab
        assertEquals("gui.just_enough_oritech.accel.rs.node_repeater",
                transKey(AcceleratorRedstoneScreen.resolveFilterNodeSubtitle(g1, AcceleratorRedstoneScreen.CalibrationMethod.SIMPLE_DUST)));
        assertEquals("gui.just_enough_oritech.accel.rs.node_repeater",
                transKey(AcceleratorRedstoneScreen.resolveFilterNodeSubtitle(g1, AcceleratorRedstoneScreen.CalibrationMethod.COMPACT)));

        // Simple (Dust) tab always shows exact dust count for Lv.2..15
        assertEquals("gui.just_enough_oritech.accel.rs.node_dust",
                transKey(AcceleratorRedstoneScreen.resolveFilterNodeSubtitle(g8, AcceleratorRedstoneScreen.CalibrationMethod.SIMPLE_DUST)));
        assertEquals("gui.just_enough_oritech.accel.rs.node_dust",
                transKey(AcceleratorRedstoneScreen.resolveFilterNodeSubtitle(g12, AcceleratorRedstoneScreen.CalibrationMethod.SIMPLE_DUST)));
        assertEquals("gui.just_enough_oritech.accel.rs.node_dust",
                transKey(AcceleratorRedstoneScreen.resolveFilterNodeSubtitle(g15, AcceleratorRedstoneScreen.CalibrationMethod.SIMPLE_DUST)));

        // Compact tab switches between Lectern (Lv.2..14) and Redstone Block (Lv.15)
        assertEquals("gui.just_enough_oritech.accel.rs.node_lectern",
                transKey(AcceleratorRedstoneScreen.resolveFilterNodeSubtitle(g8, AcceleratorRedstoneScreen.CalibrationMethod.COMPACT)));
        assertEquals("gui.just_enough_oritech.accel.rs.node_lectern",
                transKey(AcceleratorRedstoneScreen.resolveFilterNodeSubtitle(g12, AcceleratorRedstoneScreen.CalibrationMethod.COMPACT)));
        assertEquals("gui.just_enough_oritech.accel.rs.node_rs_block",
                transKey(AcceleratorRedstoneScreen.resolveFilterNodeSubtitle(g15, AcceleratorRedstoneScreen.CalibrationMethod.COMPACT)));

        // Scroll clamp invariants
        assertEquals(0, AcceleratorRedstoneScreen.clampScroll(-50, 400, 130));
        assertEquals(120, AcceleratorRedstoneScreen.clampScroll(120, 400, 130));
        assertEquals(270, AcceleratorRedstoneScreen.clampScroll(999, 400, 130));
        assertEquals(0, AcceleratorRedstoneScreen.clampScroll(40, 100, 130));

        // Method tabs (Filter: Dust / No Dust) appear in BOTH Detailed and Compact whenever speed trigger > Lv.1
        assertFalse(AcceleratorRedstoneScreen.shouldShowMethodTabs(gLoop));
        assertFalse(AcceleratorRedstoneScreen.shouldShowMethodTabs(g1));
        assertTrue(AcceleratorRedstoneScreen.shouldShowMethodTabs(g8));
        assertTrue(AcceleratorRedstoneScreen.shouldShowMethodTabs(g12));
        assertTrue(AcceleratorRedstoneScreen.shouldShowMethodTabs(g15));

        // Compact Row #3 text dynamically tracks the selected Filter: Dust / No Dust tab
        assertEquals("gui.just_enough_oritech.accel.rs.compact_filter_lvl1",
                transKey(AcceleratorRedstoneScreen.resolveCompactFilterRowText(g1, AcceleratorRedstoneScreen.CalibrationMethod.SIMPLE_DUST)));
        assertEquals("gui.just_enough_oritech.accel.rs.compact_filter_dust",
                transKey(AcceleratorRedstoneScreen.resolveCompactFilterRowText(g15, AcceleratorRedstoneScreen.CalibrationMethod.SIMPLE_DUST)));
        assertEquals("gui.just_enough_oritech.accel.rs.compact_filter_rsblock",
                transKey(AcceleratorRedstoneScreen.resolveCompactFilterRowText(g15, AcceleratorRedstoneScreen.CalibrationMethod.COMPACT)));
        assertEquals("gui.just_enough_oritech.accel.rs.compact_filter_lectern",
                transKey(AcceleratorRedstoneScreen.resolveCompactFilterRowText(g12, AcceleratorRedstoneScreen.CalibrationMethod.COMPACT)));

        // Compact window must physically shrink noticeably compared to Detailed window (both with & without filter tabs)
        assertTrue(AcceleratorRedstoneScreen.panelWidthFor(AcceleratorRedstoneScreen.ViewMode.COMPACT)
                < AcceleratorRedstoneScreen.panelWidthFor(AcceleratorRedstoneScreen.ViewMode.DETAILED));
        assertTrue(AcceleratorRedstoneScreen.panelHeightFor(AcceleratorRedstoneScreen.ViewMode.COMPACT, true)
                < AcceleratorRedstoneScreen.panelHeightFor(AcceleratorRedstoneScreen.ViewMode.DETAILED, true) - 60);
        assertEquals(AcceleratorRedstoneScreen.PANEL_H_COMPACT_NO_TABS,
                AcceleratorRedstoneScreen.panelHeightFor(AcceleratorRedstoneScreen.ViewMode.COMPACT, false));
    }

    @Test
    void clientPreferencesPersistLastSelectedRedstoneModesAcrossReload(@TempDir Path tempDir) throws Exception {
        Path prefsFile = tempDir.resolve("client_prefs.json");
        var first = new ClientPreferences(prefsFile);
        assertEquals(AcceleratorSimulatorWidget.UiMode.SIMPLE, first.acceleratorUiMode(),
                "Fresh preferences must default to Simple Plug & Play Mode");
        assertTrue(first.autoDesignRedstone(),
                "Fresh preferences must default Plug & Play Auto-Redstone to ON");
        assertEquals(AcceleratorRedstoneScreen.ViewMode.DETAILED, first.redstoneViewMode());
        assertEquals(AcceleratorRedstoneScreen.CalibrationMethod.SIMPLE_DUST, first.redstoneFilterMethod());

        first.setRedstoneViewMode(AcceleratorRedstoneScreen.ViewMode.COMPACT);
        first.setRedstoneFilterMethod(AcceleratorRedstoneScreen.CalibrationMethod.COMPACT);
        first.setAcceleratorUiMode(AcceleratorSimulatorWidget.UiMode.ADVANCED);
        first.setAutoDesignRedstone(false);

        // Fresh instance reading the same file must restore all choices
        var reloaded = new ClientPreferences(prefsFile);
        assertEquals(AcceleratorSimulatorWidget.UiMode.ADVANCED, reloaded.acceleratorUiMode());
        assertFalse(reloaded.autoDesignRedstone(), "autoDesignRedstone=false must persist across reloads");
        assertEquals(AcceleratorRedstoneScreen.ViewMode.COMPACT, reloaded.redstoneViewMode());
        assertEquals(AcceleratorRedstoneScreen.CalibrationMethod.COMPACT, reloaded.redstoneFilterMethod());

        // Switching back to Simple / Detailed / Auto-Redstone ON also persists cleanly
        reloaded.setAcceleratorUiMode(AcceleratorSimulatorWidget.UiMode.SIMPLE);
        reloaded.setRedstoneViewMode(AcceleratorRedstoneScreen.ViewMode.DETAILED);
        reloaded.setAutoDesignRedstone(true);
        var third = new ClientPreferences(prefsFile);
        assertEquals(AcceleratorSimulatorWidget.UiMode.SIMPLE, third.acceleratorUiMode());
        assertEquals(AcceleratorRedstoneScreen.ViewMode.DETAILED, third.redstoneViewMode());
        assertEquals(AcceleratorRedstoneScreen.CalibrationMethod.COMPACT, third.redstoneFilterMethod());
        assertTrue(third.autoDesignRedstone(), "autoDesignRedstone=true must persist across reloads");

        // Legacy v1.1.0 client_prefs.json (no acceleratorUiMode key) upgrades cleanly to SIMPLE + autoDesignRedstone=true
        Path legacyFile = tempDir.resolve("legacy_prefs.json");
        java.nio.file.Files.writeString(legacyFile,
                "{\"redstoneViewMode\":\"COMPACT\",\"redstoneFilterMethod\":\"COMPACT\",\"autoDesignRedstone\":false}");
        var upgraded = new ClientPreferences(legacyFile);
        assertEquals(AcceleratorSimulatorWidget.UiMode.SIMPLE, upgraded.acceleratorUiMode());
        assertTrue(upgraded.autoDesignRedstone(), "Legacy v1.1.0 prefs must upgrade to default Plug & Play Auto-Redstone ON");
        assertEquals(AcceleratorRedstoneScreen.ViewMode.COMPACT, upgraded.redstoneViewMode());
        assertEquals(AcceleratorRedstoneScreen.CalibrationMethod.COMPACT, upgraded.redstoneFilterMethod());
    }

    @Test
    void simpleModeAutoBuildsPlugAndPlayLayoutsAndTogglesRedstoneCleanly() {
        var wb = AcceleratorWorkbench.INSTANCE;
        var origGoal = wb.goalMode;
        int origIdx = wb.selectedRecipeIndex;
        int origCustom = wb.customTargetSpeed;
        var origInject = wb.injectionMode;
        var origReq = wb.lastRequest;
        var origLayout = wb.layout.copy();
        boolean origPrefRs = ClientPreferences.INSTANCE.autoDesignRedstone();
        try {
            var starterRecipe = new ReactorConfigPayload.CollisionRecipe(
                    "oritech:particle/fluxite", List.of("minecraft:amethyst_shard"), List.of("minecraft:redstone"),
                    "oritech:fluxite", 1, 500);
            var netherStarRecipe = new ReactorConfigPayload.CollisionRecipe(
                    "oritech:particle/nether_star", List.of("oritech:heisenberg_compensator"), List.of("oritech:overcharged_crystal"),
                    "minecraft:nether_star", 1, 15_000);
            var ftb2Cfg = new AcceleratorConfig(10, 2.5, 10, 5_000_000L, 5_000, 15_000, 15_000, 1_000_000, 1.0, 50_000, true);
            var payload = new ReactorConfigPayload(
                    "2.0.0-exp17", true, true, 14, 38, 16, 4, 100, 4000, 400, 75_000,
                    true, 0, List.of(), List.of(), "",
                    true, true, "", ftb2Cfg,
                    List.of(starterRecipe, netherStarRecipe));
            ClientRuntimeConfig.accept(payload);
            ClientPreferences.INSTANCE.setAutoDesignRedstone(true);

            // 1. Selecting Nether Star (15,000 J) in Simple Mode auto-builds verified Plug-and-Play Delayed Collider
            wb.applySimpleTargetChoice(new AcceleratorTargetPickerScreen.TargetChoice.RecipeChoice(1, netherStarRecipe));
            assertNotNull(wb.simulation);
            assertTrue(wb.simulation.isSuccess(15_000), "Simple Mode Nether Star build must pass simulation");
            assertEquals(AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER, wb.injectionMode);
            assertTrue(wb.layout.hasRedstone(), "Plug-and-Play Auto-Redstone must be embedded by default");
            assertTrue(wb.isSimpleAutoRedstoneActive());

            // 2. Selecting FTB2 End Portal (15,001 J) auto-builds verified 2-controller Plug-and-Play collider
            wb.applySimpleTargetChoice(new AcceleratorTargetPickerScreen.TargetChoice.SpecialChoice(
                    AcceleratorDesigner.GoalMode.END_PORTAL, ftb2Cfg.requiredEndPortalEnergy()));
            assertNotNull(wb.simulation);
            assertTrue(wb.simulation.isSuccess(15_001), "Simple Mode End Portal build must exceed 15,000 J");
            assertEquals(AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER, wb.injectionMode);
            assertTrue(wb.layout.hasRedstone());

            // 3. Selecting Black Hole (15,001 m/s) auto-builds verified Switch-Ring Ejector with Auto-Redstone
            wb.applySimpleTargetChoice(new AcceleratorTargetPickerScreen.TargetChoice.SpecialChoice(
                    AcceleratorDesigner.GoalMode.BLACK_HOLE, ftb2Cfg.requiredBlackHoleSpeed()));
            assertNotNull(wb.simulation);
            assertTrue(wb.simulation.isSuccess(15_001), "Simple Mode Black Hole build must exceed 15,000 m/s");
            assertEquals(AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH, wb.injectionMode);
            assertTrue(wb.layout.hasRedstone());

            // 4. Toggling Auto-Redstone OFF in Simple Mode rebuilds clean bare layout without vanilla redstone
            wb.applySimpleTargetChoice(new AcceleratorTargetPickerScreen.TargetChoice.RecipeChoice(0, starterRecipe));
            assertTrue(wb.isSimpleAutoRedstoneActive());
            wb.toggleSimpleAutoRedstone();
            assertFalse(wb.isSimpleAutoRedstoneActive());
            assertFalse(wb.layout.hasRedstone(), "Toggling Auto-Redstone OFF must rebuild without vanilla redstone");
            assertNotNull(wb.simulation);
            assertTrue(wb.simulation.isSuccess(500), "Bare 500 J layout must still pass simulation");

            // 5. Toggling Auto-Redstone back ON restores embedded vanilla redstone
            wb.toggleSimpleAutoRedstone();
            assertTrue(wb.isSimpleAutoRedstoneActive());
            assertTrue(wb.layout.hasRedstone());
            assertTrue(wb.simulation.isSuccess(500));
        } finally {
            ClientPreferences.INSTANCE.setAutoDesignRedstone(origPrefRs);
            ClientRuntimeConfig.reset();
            wb.goalMode = origGoal;
            wb.selectedRecipeIndex = origIdx;
            wb.customTargetSpeed = origCustom;
            wb.injectionMode = origInject;
            wb.lastRequest = origReq;
            wb.layout.replaceWith(origLayout);
        }
    }

    @Test
    void simpleRequestUsesSwitchEjectorForCustomSpeedAndRespectsSimplePriority() {
        var wb = AcceleratorWorkbench.INSTANCE;
        var origGoal = wb.goalMode;
        int origCustom = wb.customTargetSpeed;
        var origPriority = wb.simplePriority;
        var origInject = wb.injectionMode;
        var origReq = wb.lastRequest;
        var origLayout = wb.layout.copy();
        boolean origPrefRs = ClientPreferences.INSTANCE.autoDesignRedstone();
        try {
            var payload = new ReactorConfigPayload(
                    "2.0.0-exp17", true, true, 66, 128, 16, 4, 100, 2000, 200, 100,
                    true, 100, List.of(), List.of(), "",
                    true, true, "", AcceleratorConfig.DEFAULT, List.of());
            ClientRuntimeConfig.accept(payload);
            ClientPreferences.INSTANCE.setAutoDesignRedstone(true);

            wb.goalMode = AcceleratorDesigner.GoalMode.CUSTOM_SPEED;
            wb.customTargetSpeed = 1_500;
            for (var priority : AcceleratorDesigner.Priority.values()) {
                wb.simplePriority = priority;
                var req = wb.buildSimpleRequest(true);
                assertEquals(AcceleratorDesigner.InjectionPlan.SWITCH_EJECTOR, req.injectionPlan(),
                        "CUSTOM_SPEED in Simple Mode must use SWITCH_EJECTOR");
                assertEquals(priority, req.priority(), "Simple request must respect wb.simplePriority");
            }

            wb.simplePriority = AcceleratorDesigner.Priority.BALANCED;
            wb.applySimpleTargetChoice(new AcceleratorTargetPickerScreen.TargetChoice.SpecialChoice(
                    AcceleratorDesigner.GoalMode.CUSTOM_SPEED, 1_500));
            assertNotNull(wb.simulation);
            assertEquals(AcceleratorSimulation.Status.EJECTED_AT_TARGET, wb.simulation.status());
            assertTrue(wb.simulation.isSuccess(1_500), "Simple Mode CUSTOM_SPEED build must pass with EJECTED_AT_TARGET");
        } finally {
            ClientPreferences.INSTANCE.setAutoDesignRedstone(origPrefRs);
            ClientRuntimeConfig.reset();
            wb.goalMode = origGoal;
            wb.customTargetSpeed = origCustom;
            wb.simplePriority = origPriority;
            wb.injectionMode = origInject;
            wb.lastRequest = origReq;
            wb.layout.replaceWith(origLayout);
        }
    }

    @Test
    void acceleratorTourBuildsAccurateStepsAndCameraFlightsAcrossAllGoalModes() {
        var wb = AcceleratorWorkbench.INSTANCE;
        var origGoal = wb.goalMode;
        int origIdx = wb.selectedRecipeIndex;
        int origCustom = wb.customTargetSpeed;
        var origPriority = wb.simplePriority;
        var origInject = wb.injectionMode;
        var origReq = wb.lastRequest;
        var origLayout = wb.layout.copy();
        boolean origPrefRs = ClientPreferences.INSTANCE.autoDesignRedstone();
        try {
            // Use 2-entry tag lists so headless unit tests do not require Minecraft item registry bootstrap.
            var coalRecipe = new ReactorConfigPayload.CollisionRecipe(
                    "oritech:particle/diamond",
                    List.of("minecraft:coal", "minecraft:charcoal"),
                    List.of("minecraft:coal", "minecraft:charcoal"),
                    "minecraft:diamond", 1, 500);
            var payload = new ReactorConfigPayload(
                    "2.0.0-exp17", true, true, 66, 128, 16, 4, 100, 2000, 200, 100,
                    true, 100, List.of(), List.of(), "",
                    true, true, "", AcceleratorConfig.DEFAULT, List.of(coalRecipe));
            ClientRuntimeConfig.accept(payload);
            wb.simplePriority = AcceleratorDesigner.Priority.BALANCED;

            var tour = new AcceleratorTour();
            int maxDist = AcceleratorConfig.DEFAULT.maxGateDist();

            // 1. Plug-and-Play Collision Recipe: C1, C2, S, X available; 5 steps; camera steps & resets cleanly
            ClientPreferences.INSTANCE.setAutoDesignRedstone(true);
            wb.applySimpleTargetChoice(new AcceleratorTargetPickerScreen.TargetChoice.RecipeChoice(0, coalRecipe));
            var guidePnp = AcceleratorRedstoneGuide.analyze(wb.layout, wb.simulation, wb.injectionMode,
                    wb.effectiveTargetSpeed(), true, AcceleratorConfig.DEFAULT);
            tour.refresh(guidePnp, AssemblyPreview.computeOccupiedBounds(
                    wb.layout.placements(Rotation.NONE, net.minecraft.world.level.block.Mirror.NONE, maxDist),
                    wb.layout.width(), wb.layout.length()));
            assertTrue(tour.count() >= 5, "Plug-and-Play collision recipe should have power, C1, C2, start, collect steps");
            assertTrue(tour.available(AcceleratorTour.Point.C1));
            assertTrue(tour.available(AcceleratorTour.Point.C2));
            assertTrue(tour.available(AcceleratorTour.Point.S));
            assertTrue(tour.available(AcceleratorTour.Point.X));

            tour.step(1);
            assertTrue(tour.guiding());
            assertEquals(AcceleratorTour.Point.C1, tour.focused());
            wb.previewZoom = 2.5f;
            wb.previewPanX = 3.0f;
            wb.previewPanZ = -2.0f;
            tour.reset();
            assertFalse(tour.guiding());
            assertNull(tour.focused());
            assertEquals(1.0f, wb.previewZoom, 1e-4f);
            assertEquals(0.0f, wb.previewPanX, 1e-4f);
            assertEquals(0.0f, wb.previewPanZ, 1e-4f);

            // 2. Manual Redstone Collision Recipe: includes Sensor S trigger step
            wb.toggleSimpleAutoRedstone();
            var guideManual = AcceleratorRedstoneGuide.analyze(wb.layout, wb.simulation, wb.injectionMode,
                    wb.effectiveTargetSpeed(), true, AcceleratorConfig.DEFAULT);
            tour.refresh(guideManual, AssemblyPreview.computeOccupiedBounds(
                    wb.layout.placements(Rotation.NONE, net.minecraft.world.level.block.Mirror.NONE, maxDist),
                    wb.layout.width(), wb.layout.length()));
            assertTrue(tour.count() >= 6, "Manual collision recipe must include Sensor S wiring step");
            boolean hasSensorStep = false;
            for (int i = 0; i < tour.count(); i++) {
                tour.step(i);
                if (tour.current().point() == AcceleratorTour.Point.S) hasSensorStep = true;
            }
            assertTrue(hasSensorStep, "Manual collision tour must focus Sensor S");

            // 3. Black Hole: SW available and included in tour
            ClientPreferences.INSTANCE.setAutoDesignRedstone(true);
            wb.applySimpleTargetChoice(new AcceleratorTargetPickerScreen.TargetChoice.SpecialChoice(
                    AcceleratorDesigner.GoalMode.BLACK_HOLE, AcceleratorConfig.DEFAULT.requiredBlackHoleSpeed()));
            var guideBh = AcceleratorRedstoneGuide.analyze(wb.layout, wb.simulation, wb.injectionMode,
                    wb.effectiveTargetSpeed(), false, AcceleratorConfig.DEFAULT);
            tour.refresh(guideBh, AssemblyPreview.computeOccupiedBounds(
                    wb.layout.placements(Rotation.NONE, net.minecraft.world.level.block.Mirror.NONE, maxDist),
                    wb.layout.width(), wb.layout.length()));
            assertTrue(tour.count() >= 4, "Black Hole tour must cover power, C1, SW portal aim, and launch");
            assertTrue(tour.available(AcceleratorTour.Point.SW));
            assertFalse(tour.available(AcceleratorTour.Point.X));

            // 4. Custom Speed: SW available and tour steps cleanly without collision point X
            wb.applySimpleTargetChoice(new AcceleratorTargetPickerScreen.TargetChoice.SpecialChoice(
                    AcceleratorDesigner.GoalMode.CUSTOM_SPEED, 1_500));
            var guideCustom = AcceleratorRedstoneGuide.analyze(wb.layout, wb.simulation, wb.injectionMode,
                    wb.effectiveTargetSpeed(), false, AcceleratorConfig.DEFAULT);
            tour.refresh(guideCustom, AssemblyPreview.computeOccupiedBounds(
                    wb.layout.placements(Rotation.NONE, net.minecraft.world.level.block.Mirror.NONE, maxDist),
                    wb.layout.width(), wb.layout.length()));
            assertTrue(tour.count() >= 3);
            assertTrue(tour.available(AcceleratorTour.Point.C1));
            assertTrue(tour.available(AcceleratorTour.Point.SW));
        } finally {
            ClientPreferences.INSTANCE.setAutoDesignRedstone(origPrefRs);
            ClientRuntimeConfig.reset();
            wb.goalMode = origGoal;
            wb.selectedRecipeIndex = origIdx;
            wb.customTargetSpeed = origCustom;
            wb.simplePriority = origPriority;
            wb.injectionMode = origInject;
            wb.lastRequest = origReq;
            wb.layout.replaceWith(origLayout);
            wb.resetPreviewView();
        }
    }

    @Test
    void langFilesHaveExactParityAndAccurateControllerCollectionGuidance() throws Exception {
        Path enPath = Path.of("src/main/resources/assets/just_enough_oritech/lang/en_us.json");
        Path ruPath = Path.of("src/main/resources/assets/just_enough_oritech/lang/ru_ru.json");
        var en = JsonParser.parseString(Files.readString(enPath, StandardCharsets.UTF_8)).getAsJsonObject();
        var ru = JsonParser.parseString(Files.readString(ruPath, StandardCharsets.UTF_8)).getAsJsonObject();

        assertEquals(new TreeSet<>(en.keySet()), new TreeSet<>(ru.keySet()),
                "en_us.json and ru_ru.json must contain the exact same translation keys");

        String enCollect = en.get("gui.just_enough_oritech.accel.astra.collect").getAsString();
        String ruCollect = ru.get("gui.just_enough_oritech.accel.astra.collect").getAsString();
        assertTrue(enCollect.contains("C1") && enCollect.contains("C2"),
                "EN collect step must direct players to Controllers C1 and C2, got: " + enCollect);
        assertFalse(enCollect.toLowerCase(java.util.Locale.ROOT).contains("beneath x"),
                "EN collect step must not claim crafted items drop beneath ring X");
        assertTrue(ruCollect.contains("C1") && ruCollect.contains("C2"),
                "RU collect step must direct players to Controllers C1 and C2, got: " + ruCollect);
        assertFalse(ruCollect.toLowerCase(java.util.Locale.ROOT).contains("под точкой x"),
                "RU collect step must not claim crafted items drop beneath ring X");
    }

    private static String transKey(net.minecraft.network.chat.Component c) {
        return c.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tc ? tc.getKey() : c.getString();
    }

    private static double rgbDistance(int c1, int c2) {
        double dr = ((c1 >> 16) & 0xFF) - ((c2 >> 16) & 0xFF);
        double dg = ((c1 >> 8) & 0xFF) - ((c2 >> 8) & 0xFF);
        double db = (c1 & 0xFF) - (c2 & 0xFF);
        return Math.sqrt(dr * dr + dg * dg + db * db);
    }
}
