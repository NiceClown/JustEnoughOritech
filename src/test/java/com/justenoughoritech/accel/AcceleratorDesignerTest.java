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

        // Strict maxRampTicks = 120 (6 seconds) for 500 J
        var timeLimited = new AcceleratorDesigner.Request(
                AcceleratorDesigner.GoalMode.COLLISION_RECIPE, 500,
                AcceleratorDesigner.InjectionPlan.AUTO_DELAYED,
                120, 0, 0, 64, AcceleratorDesigner.Priority.FAST_RAMP, true, false);
        var timeRes = AcceleratorDesigner.design(timeLimited, AcceleratorConfig.DEFAULT);
        assertTrue(timeRes.simulation().isSuccess(500));
        assertTrue(timeRes.simulation().ticksElapsed() <= 120,
                "Expected <= 120 ticks, got " + timeRes.simulation().ticksElapsed());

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
}
