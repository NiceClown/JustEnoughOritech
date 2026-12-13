package com.justenoughoritech.accel;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AcceleratorSimulationTest {

    @Test
    void sensorComparatorMatchesOritechBytecodeThresholdsExactly() {
        assertEquals(0, AcceleratorConfig.sensorComparatorOutput(0));
        assertEquals(1, AcceleratorConfig.sensorComparatorOutput(1));
        assertEquals(1, AcceleratorConfig.sensorComparatorOutput(10));
        assertEquals(2, AcceleratorConfig.sensorComparatorOutput(50));
        assertEquals(6, AcceleratorConfig.sensorComparatorOutput(250));
        assertEquals(7, AcceleratorConfig.sensorComparatorOutput(500));
        assertEquals(8, AcceleratorConfig.sensorComparatorOutput(750));
        assertEquals(9, AcceleratorConfig.sensorComparatorOutput(1_000));
        assertEquals(11, AcceleratorConfig.sensorComparatorOutput(5_000));
        assertEquals(13, AcceleratorConfig.sensorComparatorOutput(10_000));
        assertEquals(14, AcceleratorConfig.sensorComparatorOutput(15_000));
        assertEquals(15, AcceleratorConfig.sensorComparatorOutput(15_001));
    }

    @Test
    void startupMaxGateDistAllowsD2EmptyChamferButRequiresGuideForD3() {
        // D=2 empty chamfer: 2*sqrt(2)=2.828, (int)=2 <= 2.0 -> succeeds on Lap 1!
        var req = AcceleratorDesigner.Request.compactCollider(100);
        var ringD2 = AcceleratorDesigner.buildOctagon(5, 2, 4, req, AcceleratorConfig.DEFAULT);
        var resD2 = AcceleratorSimulation.simulate(ringD2, AcceleratorConfig.DEFAULT,
                AcceleratorSimulation.SimParams.forTarget(100, AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER));
        assertEquals(AcceleratorSimulation.Status.COLLIDED, resD2.status());
        assertTrue(resD2.collisionEnergy() >= 100);

        // D=3 with diagonal guides removed: 3*sqrt(2)=4.24 -> (int)=4 > 2.0 on Lap 1 -> DERAILED_NO_GATE!
        var ringD3 = AcceleratorDesigner.buildOctagon(5, 3, 6, req, AcceleratorConfig.DEFAULT);
        // Strip the 4 diagonal guides at k=2
        ringD3.set(1, 3, AcceleratorParts.Kind.EMPTY);
        ringD3.set(9, 3, AcceleratorParts.Kind.EMPTY);
        ringD3.set(1, 9, AcceleratorParts.Kind.EMPTY);
        ringD3.set(9, 9, AcceleratorParts.Kind.EMPTY);
        var resBrokenD3 = AcceleratorSimulation.simulate(ringD3, AcceleratorConfig.DEFAULT,
                AcceleratorSimulation.SimParams.forTarget(100, AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER));
        assertEquals(AcceleratorSimulation.Status.DERAILED_NO_GATE, resBrokenD3.status());
        assertNotNull(resBrokenD3.failureCell());

        // D=3 intact (with diagonal motor guides) succeeds cleanly!
        var ringD3Guided = AcceleratorDesigner.buildOctagon(5, 3, 6, req, AcceleratorConfig.DEFAULT);
        var resGuidedD3 = AcceleratorSimulation.simulate(ringD3Guided, AcceleratorConfig.DEFAULT,
                AcceleratorSimulation.SimParams.forTarget(100, AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER));
        assertEquals(AcceleratorSimulation.Status.COLLIDED, resGuidedD3.status());
    }

    @Test
    void exp17TripleMinAndExp12SumBendFormulasDivergeAsExpected() {
        // S=3, D=1: straight arm=2 blocks between corners, diag=1.414.
        // exp17 (3*min + max): 3*1.414 + 2 = 6.24 -> max bend speed = (6.24 * 2.5)^2 ≈ 243 m/s
        // exp12 (a + b): 1.414 + 2 = 3.414 -> max bend speed = (3.414 * 2.5)^2 ≈ 72 m/s
        var small = AcceleratorDesigner.buildOctagon(3, 1, 2,
                AcceleratorDesigner.Request.compactCollider(150), AcceleratorConfig.DEFAULT);

        var exp17Cfg = AcceleratorConfig.DEFAULT;
        var exp12Cfg = new AcceleratorConfig(10, 2.5, 10, 5_000_000L, 5_000, 10_000, 15_000,
                1_000_000, 1.0, 50_000, false);

        var sim17 = AcceleratorSimulation.simulate(small, exp17Cfg,
                AcceleratorSimulation.SimParams.forTarget(150, AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER));
        var sim12 = AcceleratorSimulation.simulate(small, exp12Cfg,
                AcceleratorSimulation.SimParams.forTarget(150, AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER));

        assertEquals(AcceleratorSimulation.Status.COLLIDED, sim17.status(),
                "exp17 3*min+max should easily handle 150 m/s on S=3,D=1");
        assertEquals(AcceleratorSimulation.Status.DERAILED_FAST, sim12.status(),
                "exp12 a+b must derail before 150 m/s on S=3,D=1");
        assertTrue(sim12.peakSpeed() < 120, "exp12 derail speed was " + sim12.peakSpeed());
    }

    @Test
    void motorRfCostBufferOverflowAndSwitchEjectorWorkAccurately() {
        // Switch ejector targeting 1000 m/s
        var req = AcceleratorDesigner.Request.switchEjector(AcceleratorDesigner.GoalMode.CUSTOM_SPEED, 1_000, false);
        var built = AcceleratorDesigner.design(req, AcceleratorConfig.DEFAULT);
        assertEquals(AcceleratorSimulation.Status.EJECTED_AT_TARGET, built.simulation().status());
        assertTrue(built.simulation().peakSpeed() >= 1_000);
        // Sum of v * 10 for v=1..999 is ~5,000,000 RF
        assertTrue(built.simulation().totalMotorRf() > 4_000_000L);
        assertFalse(built.simulation().motorBufferExceeded());

        // Tiny motor RF buffer triggers motorBufferExceeded flag cleanly
        var tinyBufCfg = new AcceleratorConfig(10, 2.5, 10, 1_000L, 5_000, 10_000, 15_000,
                1_000_000, 1.0, 50_000, true);
        var simTinyBuf = AcceleratorSimulation.simulate(built.layout(), tinyBufCfg,
                AcceleratorSimulation.SimParams.forTarget(1_000, AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH));
        assertTrue(simTinyBuf.motorBufferExceeded());
    }

    @Test
    void delayedVsSimultaneousColliderBehaviorMatchesOritechPhysics() {
        var designed = AcceleratorDesigner.design(
                AcceleratorDesigner.Request.compactCollider(500), AcceleratorConfig.DEFAULT);

        var delayed = AcceleratorSimulation.simulate(designed.layout(), AcceleratorConfig.DEFAULT,
                AcceleratorSimulation.SimParams.forTarget(500, AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER));
        assertEquals(AcceleratorSimulation.Status.COLLIDED, delayed.status());
        assertTrue(delayed.collisionEnergy() >= 500);
        assertNotNull(delayed.collisionCell());
        assertFalse(delayed.frames().isEmpty());

        var simultaneous = AcceleratorSimulation.simulate(designed.layout(), AcceleratorConfig.DEFAULT,
                AcceleratorSimulation.SimParams.forTarget(500, AcceleratorSimulation.InjectionMode.SIMULTANEOUS_COLLIDER));
        assertEquals(AcceleratorSimulation.Status.COLLIDED, simultaneous.status());
        assertTrue(simultaneous.collisionEnergy() < 100,
                "Simultaneous injection on a compact ring collides on Lap 1 at low energy: " + simultaneous.collisionEnergy());
    }

    @Test
    void tachyonCollectorsRecoverPositiveRfNearCollision() {
        var req = new AcceleratorDesigner.Request(
                AcceleratorDesigner.GoalMode.COLLISION_RECIPE, 2500,
                AcceleratorDesigner.InjectionPlan.AUTO_DELAYED,
                0, 0, 0, 64, AcceleratorDesigner.Priority.BALANCED, true, true);
        var designed = AcceleratorDesigner.design(req, AcceleratorConfig.DEFAULT);
        assertTrue(designed.layout().count(AcceleratorParts.Kind.TACHYON_COLLECTOR) > 0);
        assertEquals(AcceleratorSimulation.Status.COLLIDED, designed.simulation().status());
        assertTrue(designed.simulation().collisionEnergy() >= 2500);
        assertTrue(designed.simulation().tachyonMaxRange() > 0);
    }

    @Test
    void realOritechDeltaTime005fMatchesOneMeterPerSecondStartupPhysics() {
        // Under real Oritech 2.0.0 AcceleratorParticleLogic.update(): remaining = velocity * 0.05f blocks/tick.
        // Starting at v=1 m/s, crossing even 1 single block to the first adjacent motor takes 18 ticks (0.9s),
        // because distToNext starts at 1.0 and reach threshold is distToNext - 0.1 (0.90 / 0.05 = 18 ticks).
        var ring = AcceleratorDesigner.buildOctagon(5, 1, 12,
                AcceleratorDesigner.Request.compactCollider(10), AcceleratorConfig.DEFAULT);
        var sim = AcceleratorSimulation.simulate(ring, AcceleratorConfig.DEFAULT,
                new AcceleratorSimulation.SimParams(2, AcceleratorSimulation.InjectionMode.SINGLE_BEAM_LOOP,
                        AcceleratorSimulation.SwitchOverride.AUTO_AT_TARGET, false, 200, 0));
        assertEquals(AcceleratorSimulation.Status.TARGET_REACHED, sim.status());
        assertTrue(sim.ticksElapsed() >= 18,
                "Reaching v=2 from v=1 at 0.05 blocks/tick must take at least 18 ticks, got " + sim.ticksElapsed());
    }
}
