package com.justenoughoritech.accel;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AcceleratorDesignerTest {

    @Test
    void autoDesignerBuildsVerifiedCollidersAcrossAllRecipeTiers() {
        for (int energy : new int[]{ 500, 1_000, 2_500, 5_000, 10_000 }) {
            var res = AcceleratorDesigner.design(
                    AcceleratorDesigner.Request.compactCollider(energy),
                    AcceleratorConfig.DEFAULT);
            assertNotNull(res.layout(), "Null layout for " + energy);
            assertTrue(res.layout().validationErrors().isEmpty(), "Validation errors for " + energy);
            assertEquals(AcceleratorSimulation.Status.COLLIDED, res.simulation().status(),
                    "Expected COLLIDED for " + energy + ", got " + res.simulation().status());
            assertTrue(res.simulation().collisionEnergy() >= energy,
                    "Expected >= " + energy + " J, got " + res.simulation().collisionEnergy());
            assertEquals(2, res.layout().count(AcceleratorParts.Kind.CONTROLLER),
                    "Collider should place 2 opposing controllers");
            assertTrue(res.layout().count(AcceleratorParts.Kind.SENSOR) >= 1,
                    "Sensor should be included by default");
        }
    }

    @Test
    void autoDesignerBuildsVerifiedBlackHole15000SwitchEjector() {
        var req = AcceleratorDesigner.Request.switchEjector(
                AcceleratorDesigner.GoalMode.BLACK_HOLE, 15_000, true);
        var res = AcceleratorDesigner.design(req, AcceleratorConfig.DEFAULT);
        assertEquals(AcceleratorSimulation.Status.EJECTED_AT_TARGET, res.simulation().status());
        assertTrue(res.simulation().peakSpeed() >= 15_000,
                "Expected >= 15000 m/s, got " + res.simulation().peakSpeed());
        assertEquals(1, res.layout().count(AcceleratorParts.Kind.CONTROLLER));
        assertEquals(1, res.layout().count(AcceleratorParts.Kind.SWITCH_RING));
    }

    @Test
    void flexibleConstraintsRespectMaxLapsMaxTimeMaxMotorsAndPriority() {
        // Strict maxLaps = 25 for 500 J -> requires >= 20 motors!
        var lapLimited = new AcceleratorDesigner.Request(
                AcceleratorDesigner.GoalMode.COLLISION_RECIPE, 500,
                AcceleratorDesigner.InjectionPlan.AUTO_DELAYED,
                0, 25, 0, 64, AcceleratorDesigner.Priority.BALANCED, true, false);
        var lapRes = AcceleratorDesigner.design(lapLimited, AcceleratorConfig.DEFAULT);
        assertTrue(lapRes.simulation().isSuccess(500));
        assertTrue(lapRes.simulation().lapsCompleted() <= 25,
                "Expected <= 25 laps, got " + lapRes.simulation().lapsCompleted());

        // Strict maxMotors = 4 -> must not exceed 4 motors
        var motorLimited = new AcceleratorDesigner.Request(
                AcceleratorDesigner.GoalMode.COLLISION_RECIPE, 500,
                AcceleratorDesigner.InjectionPlan.AUTO_DELAYED,
                0, 0, 4, 64, AcceleratorDesigner.Priority.LOW_COST, true, false);
        var motorRes = AcceleratorDesigner.design(motorLimited, AcceleratorConfig.DEFAULT);
        assertTrue(motorRes.simulation().isSuccess(500));
        assertTrue(motorRes.motorCount() <= 4,
                "Expected <= 4 motors, got " + motorRes.motorCount());

        // Strict maxRampTicks = 200 (10 seconds under real Oritech 0.05s/tick physics) for 500 J
        // Note: theoretical 100%-motor floor for 500 J in Oritech is ~129 ticks (6.45s).
        var timeLimited = new AcceleratorDesigner.Request(
                AcceleratorDesigner.GoalMode.COLLISION_RECIPE, 500,
                AcceleratorDesigner.InjectionPlan.AUTO_DELAYED,
                200, 0, 0, 64, AcceleratorDesigner.Priority.FAST_RAMP, true, false);
        var timeRes = AcceleratorDesigner.design(timeLimited, AcceleratorConfig.DEFAULT);
        assertTrue(timeRes.simulation().isSuccess(500));
        assertTrue(timeRes.simulation().ticksElapsed() <= 200,
                "Expected <= 200 ticks, got " + timeRes.simulation().ticksElapsed());
        assertFalse(timeRes.timeLimitMissed());

        // Compact vs Fast Ramp priority comparison for 1000 J
        var compact = AcceleratorDesigner.design(
                new AcceleratorDesigner.Request(AcceleratorDesigner.GoalMode.COLLISION_RECIPE, 1000,
                        AcceleratorDesigner.InjectionPlan.AUTO_DELAYED, 0, 0, 0, 64,
                        AcceleratorDesigner.Priority.COMPACT, true, false), AcceleratorConfig.DEFAULT);
        var fast = AcceleratorDesigner.design(
                new AcceleratorDesigner.Request(AcceleratorDesigner.GoalMode.COLLISION_RECIPE, 1000,
                        AcceleratorDesigner.InjectionPlan.AUTO_DELAYED, 0, 0, 0, 64,
                        AcceleratorDesigner.Priority.FAST_RAMP, true, false), AcceleratorConfig.DEFAULT);
        assertTrue(compact.simulation().isSuccess(1000));
        assertTrue(fast.simulation().isSuccess(1000));
        assertTrue(compact.layout().width() * compact.layout().length()
                <= fast.layout().width() * fast.layout().length());
        assertTrue(fast.simulation().ticksElapsed() <= compact.simulation().ticksElapsed());
    }

    @Test
    void impossibleOneSecondNetherStarRequestIsExplicitlyFlaggedAndBuildsFastestFeasibleRing() {
        // Exact user scenario: Nether Star 15000 J, Delayed Collider, 1s max time, max footprint 41, Compact, Sensor+Tachyon
        var req = new AcceleratorDesigner.Request(
                AcceleratorDesigner.GoalMode.COLLISION_RECIPE, 15_000,
                AcceleratorDesigner.InjectionPlan.AUTO_DELAYED,
                20, 0, 0, 41, AcceleratorDesigner.Priority.COMPACT, true, true);

        var est = AcceleratorDesigner.estimateFeasibility(req, AcceleratorConfig.DEFAULT);
        assertTrue(est.timeImpossible(), "1 second for 15000 J must be flagged as physically impossible");
        assertFalse(est.footprintImpossible(), "41x41 is large enough for 15000 J bend physics");
        assertTrue(est.practicalMinSeconds() > 10.0, "Practical minimum for 15000 J must exceed 10s");

        var res = AcceleratorDesigner.design(req, AcceleratorConfig.DEFAULT);
        assertEquals(AcceleratorSimulation.Status.COLLIDED, res.simulation().status());
        assertTrue(res.simulation().collisionEnergy() >= 15_000,
                "Expected >= 15000 J, got " + res.simulation().collisionEnergy());
        assertTrue(res.layout().width() <= 41 && res.layout().length() <= 41,
                "Must stay within max footprint 41");
        assertTrue(res.timeLimitMissed(), "Must explicitly report timeLimitMissed");
        assertEquals(20, res.requestedMaxTicks());
        assertEquals("gui.just_enough_oritech.accel.design_time_impossible", res.statusKey());
        assertFalse(res.exactConstraintsMet());
        assertFalse(res.simulation().singleTickMotorOverload(AcceleratorConfig.DEFAULT.motorRfCapacity()),
                "Must not overload single motor within one tick");
        // Should pack dense motors (not lazy 16 motors) to minimize ramp time as much as physically possible!
        assertTrue(res.motorCount() >= 40,
                "Expected dense motor count for impossible 1s target, got " + res.motorCount());
        assertTrue(res.simulation().secondsElapsed() < 25.0,
                "Expected fastest feasible 15000 J ramp under 25s, got " + res.simulation().secondsElapsed() + "s");
    }

    @Test
    void tightFootprintRequestExplicitlyReportsFootprintLimitMissed() {
        var req = new AcceleratorDesigner.Request(
                AcceleratorDesigner.GoalMode.COLLISION_RECIPE, 15_000,
                AcceleratorDesigner.InjectionPlan.AUTO_DELAYED,
                0, 0, 0, 15, AcceleratorDesigner.Priority.COMPACT, true, false);
        var est = AcceleratorDesigner.estimateFeasibility(req, AcceleratorConfig.DEFAULT);
        assertTrue(est.footprintImpossible());

        var res = AcceleratorDesigner.design(req, AcceleratorConfig.DEFAULT);
        assertTrue(res.footprintLimitMissed());
        assertEquals("gui.just_enough_oritech.accel.design_footprint_tight", res.statusKey());
        assertTrue(res.simulation().isSuccess(15_000));
    }

    @Test
    void coLocatedControllersAndRealisticRedstoneDelayNeverDerailAcrossAllTiers() {
        for (int energy : new int[]{ 500, 1_000, 2_500, 5_000, 8_000, 10_000, 15_000 }) {
            for (boolean plugAndPlay : new boolean[]{ false, true }) {
                var req = new AcceleratorDesigner.Request(
                        AcceleratorDesigner.GoalMode.COLLISION_RECIPE, energy,
                        AcceleratorDesigner.InjectionPlan.AUTO_DELAYED,
                        0, 0, 0, 64, AcceleratorDesigner.Priority.BALANCED, true, false, plugAndPlay);
                var res = AcceleratorDesigner.design(req, AcceleratorConfig.DEFAULT);
                assertEquals(AcceleratorSimulation.Status.COLLIDED, res.simulation().status(),
                        "Failed realistic delay sim for " + energy + " J (plugAndPlay=" + plugAndPlay + "): " + res.simulation().status());
                assertTrue(res.simulation().collisionEnergy() >= energy,
                        "Expected >= " + energy + " J, got " + res.simulation().collisionEnergy());

                // Verify Sensor (S) and C2 are co-located on the same side (never opposite sides of a large ring!)
                var guide = AcceleratorRedstoneGuide.analyze(
                        res.layout(), res.simulation(),
                        AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER, energy, true, AcceleratorConfig.DEFAULT);
                assertTrue(guide.hasController1() && guide.hasController2() && guide.hasSensor());
                int manhattanSC2 = Math.abs(guide.sensorCell().getX() - guide.controller2().cell().getX())
                        + Math.abs(guide.sensorCell().getZ() - guide.controller2().cell().getZ());
                assertTrue(manhattanSC2 <= 16,
                        "Sensor and C2 must stay co-located (<=16 blocks), got " + manhattanSC2 + " for " + energy + " J");

                // Re-verify explicitly with realistic 12-tick vanilla redstone quantization simulation
                var realistic = AcceleratorSimulation.simulate(res.layout(), AcceleratorConfig.DEFAULT,
                        AcceleratorSimulation.SimParams.realisticRedstone(
                                energy, AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER,
                                AcceleratorSimulation.SwitchOverride.AUTO_AT_TARGET, false, 16_000, 0,
                                AcceleratorSimulation.DEFAULT_REDSTONE_DELAY_TICKS));
                assertEquals(AcceleratorSimulation.Status.COLLIDED, realistic.status(),
                        "Realistic 12t redstone check derailed for " + energy + " J (plugAndPlay=" + plugAndPlay + ")");
                assertTrue(realistic.collisionEnergy() >= energy);
            }
        }
    }

    @Test
    void plugAndPlayRedstoneCircuitsAreChordlessClearOfRingsAndExactAcrossAll15Levels() {
        int[] levelTargets = { 1, 15, 60, 80, 120, 200, 300, 500, 800, 1_000, 2_500, 5_000, 7_500, 10_000, 15_000 };
        for (int target : levelTargets) {
            int expectedLvl = AcceleratorConfig.guaranteedTriggerComparator(target);
            var designed = AcceleratorDesigner.design(
                    AcceleratorDesigner.Request.plugAndPlayCollider(target), AcceleratorConfig.DEFAULT);
            var layout = designed.layout();
            assertTrue(layout.hasRedstone(), "Plug-and-play layout must include redstone for " + target);
            assertEquals(3, layout.height(), "Delayed plug-and-play layout should be 3 blocks tall (y=0..2)");

            // Verify zero redstone dust / repeater / powered smooth_stone touches ANY RING or MOTOR
            var dustCells = new java.util.ArrayList<com.justenoughoritech.sim.ReactorLayout.Placement>();
            int comparators = 0, repeaters = 0, droppers = 0, buttons = 0;
            for (var p : layout.extraPlacements()) {
                switch (p.blockId()) {
                    case "minecraft:redstone_wire" -> dustCells.add(p);
                    case "minecraft:comparator" -> comparators++;
                    case "minecraft:repeater" -> repeaters++;
                    case "minecraft:dropper" -> droppers++;
                    case "minecraft:stone_button" -> buttons++;
                }
                if ("minecraft:redstone_wire".equals(p.blockId()) || "minecraft:repeater".equals(p.blockId())) {
                    int[][] dirs = { {1,0}, {-1,0}, {0,1}, {0,-1} };
                    for (int[] d : dirs) {
                        var adj = layout.get(p.x() + d[0], p.z() + d[1]);
                        assertNotEquals(AcceleratorParts.Kind.RING, adj,
                                "Redstone at (" + p.x() + "," + p.z() + ") must never touch a RING (target=" + target + ")");
                        assertNotEquals(AcceleratorParts.Kind.MOTOR, adj,
                                "Redstone at (" + p.x() + "," + p.z() + ") must never touch a MOTOR (target=" + target + ")");
                    }
                }
            }
            assertEquals(1, comparators, "Expected 1 Comparator for target=" + target);
            assertEquals(2, droppers, "Expected 2 Droppers (C1 & C2) for target=" + target);
            assertEquals(1, buttons, "Expected 1 Stone Button (C1) for target=" + target);
            if (expectedLvl >= 3) {
                assertEquals(1, repeaters, "Expected exactly 1 Threshold Repeater for Lv." + expectedLvl);
                assertEquals(expectedLvl, dustCells.size(),
                        "Expected exact " + expectedLvl + " dust blocks for Lv." + expectedLvl + " (target=" + target + ")");
                // Verify chordless chain: every dust cell has degree <= 2 and exactly 2 endpoints with degree 1
                int endpoints = 0;
                for (var a : dustCells) {
                    int deg = 0;
                    for (var b : dustCells) {
                        if (a == b) continue;
                        int distXZ = Math.abs(a.x() - b.x()) + Math.abs(a.z() - b.z());
                        if (distXZ == 1 && Math.abs(a.y() - b.y()) <= 1) deg++;
                    }
                    assertTrue(deg >= 1 && deg <= 2,
                            "Dust chain has chord/branch (deg=" + deg + ") at Lv." + expectedLvl);
                    if (deg == 1) endpoints++;
                }
                assertEquals(2, endpoints, "Chordless dust line must have exactly 2 endpoints at Lv." + expectedLvl);
            }
        }

        // Also verify Switch Ejector Plug-and-Play (Black Hole 15,000 + Nether Portal 5,000)
        for (int spd : new int[]{ 5_000, 15_000 }) {
            var swRes = AcceleratorDesigner.design(
                    AcceleratorDesigner.Request.plugAndPlaySwitchEjector(
                            spd == 15_000 ? AcceleratorDesigner.GoalMode.BLACK_HOLE : AcceleratorDesigner.GoalMode.NETHER_PORTAL,
                            spd, false),
                    AcceleratorConfig.DEFAULT);
            assertEquals(AcceleratorSimulation.Status.EJECTED_AT_TARGET, swRes.simulation().status());
            assertTrue(swRes.layout().hasRedstone());
            long dustCount = swRes.layout().extraPlacements().stream()
                    .filter(p -> "minecraft:redstone_wire".equals(p.blockId())).count();
            assertEquals(AcceleratorConfig.guaranteedTriggerComparator(spd), dustCount);
        }
    }
}
