package com.justenoughoritech.accel;

import com.justenoughoritech.sim.ReactorLayout;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AcceleratorOrientationSolverTest {

    @Test
    void solvesAllEight45DegreeBentRingCasesExactly() {
        // 1. (WEST, SE) -> (east, 1)
        assertBentCase(1, 1, 0, 1, 2, 2, "east", "1");
        // 2. (WEST, NE) -> (east, 2)
        assertBentCase(1, 1, 0, 1, 2, 0, "east", "2");
        // 3. (EAST, NW) -> (west, 1)
        assertBentCase(1, 1, 2, 1, 0, 0, "west", "1");
        // 4. (EAST, SW) -> (west, 2)
        assertBentCase(1, 1, 2, 1, 0, 2, "west", "2");
        // 5. (NORTH, SW) -> (south, 1)
        assertBentCase(1, 1, 1, 0, 0, 2, "south", "1");
        // 6. (NORTH, SE) -> (south, 2)
        assertBentCase(1, 1, 1, 0, 2, 2, "south", "2");
        // 7. (SOUTH, NE) -> (north, 1)
        assertBentCase(1, 1, 1, 2, 2, 0, "north", "1");
        // 8. (SOUTH, NW) -> (north, 2)
        assertBentCase(1, 1, 1, 2, 0, 0, "north", "2");
    }

    private static void assertBentCase(int cx, int cz, int armX, int armZ, int diagX, int diagZ,
                                       String expectedFacing, String expectedBent) {
        var layout = new AcceleratorLayout(3, 3);
        layout.set(cx, cz, AcceleratorParts.Kind.RING);
        layout.set(armX, armZ, AcceleratorParts.Kind.RING);
        layout.set(diagX, diagZ, AcceleratorParts.Kind.RING);
        var solved = layout.solvedPropertiesMap(10);
        Map<String, String> props = solved.get(AcceleratorLayout.pack(cx, cz));
        assertEquals(expectedFacing, props.get("facing"), "facing mismatch");
        assertEquals(expectedBent, props.get("bent"), "bent mismatch");
        assertEquals("3", props.get("redstone_state"), "normal ring must have redstone_state=3");
    }

    @Test
    void solvesStraightRingsPerpendicularMotorsSensorsSwitchesAndControllers() {
        var layout = new AcceleratorLayout(7, 7);
        // X-axis straight track on z=2: (1,2)-(2,2)-(3,2)-(4,2)-(5,2)
        layout.set(1, 2, AcceleratorParts.Kind.RING);
        layout.set(2, 2, AcceleratorParts.Kind.MOTOR);
        layout.set(3, 2, AcceleratorParts.Kind.RING);
        layout.set(4, 2, AcceleratorParts.Kind.SENSOR);
        layout.set(5, 2, AcceleratorParts.Kind.SWITCH_RING);
        layout.set(6, 2, AcceleratorParts.Kind.RING); // straight exit east
        layout.set(6, 1, AcceleratorParts.Kind.RING); // NE diagonal branch
        // Outer controller north of (3,2) -> facing=north (entry ring SOUTH) -> launches WEST
        layout.set(3, 1, AcceleratorParts.Kind.CONTROLLER);
        // Tachyon collector south of track at (3,5) -> faces north toward track
        layout.set(3, 5, AcceleratorParts.Kind.TACHYON_COLLECTOR);

        var solved = layout.solvedPropertiesMap(10);

        // Straight X ring
        var ringProps = solved.get(AcceleratorLayout.pack(3, 2));
        assertEquals("east", ringProps.get("facing"));
        assertEquals("0", ringProps.get("bent"));
        assertEquals("3", ringProps.get("redstone_state"));

        // Motor & Sensor perpendicular to X-axis -> facing=north
        assertEquals("north", solved.get(AcceleratorLayout.pack(2, 2)).get("facing"));
        assertEquals("north", solved.get(AcceleratorLayout.pack(4, 2)).get("facing"));

        // 3-way switch ring at (5,2): cardinal stem WEST (4,2), straight EAST (6,2), diagonal NE (6,1) -> facing=east, bent=2, redstone_state=0
        var swProps = solved.get(AcceleratorLayout.pack(5, 2));
        assertEquals("east", swProps.get("facing"));
        assertEquals("2", swProps.get("bent"));
        assertEquals("0", swProps.get("redstone_state"));

        // Controller at (3,1) has entry ring at (3,2) SOUTH -> facing=north
        assertEquals("north", solved.get(AcceleratorLayout.pack(3, 1)).get("facing"));
        int[] launch = AcceleratorOrientationSolver.controllerLaunchVector(Direction.NORTH);
        assertArrayEquals(new int[]{ -1, 0 }, launch);

        // Collector at (3,5) points north toward track
        assertEquals("north", solved.get(AcceleratorLayout.pack(3, 5)).get("facing"));
    }

    @Test
    void octagonColliderPreservesValidPhysicsUnderAllEightRotationsAndMirrors() {
        var designed = AcceleratorDesigner.design(
                AcceleratorDesigner.Request.compactCollider(500), AcceleratorConfig.DEFAULT);
        assertTrue(designed.simulation().isSuccess(500));

        for (Rotation rot : Rotation.values()) {
            for (Mirror mir : new Mirror[]{ Mirror.NONE, Mirror.FRONT_BACK }) {
                var placements = designed.layout().placements(rot, mir, 10);
                assertEquals(designed.layout().totalBlocks(), placements.size(),
                        "Placement count must stay constant for " + rot + " / " + mir);

                // Reconstruct rotated layout and verify simulation still collides at >= 500 J!
                int outW = designed.layout().buildWidth(rot);
                int outL = designed.layout().buildLength(rot);
                var rebuilt = new AcceleratorLayout(outW, outL);
                for (ReactorLayout.Placement p : placements) {
                    AcceleratorParts.Kind k = switch (p.blockId()) {
                        case AcceleratorParts.RING_BLOCK -> "0".equals(p.properties().get("redstone_state"))
                                ? AcceleratorParts.Kind.SWITCH_RING : AcceleratorParts.Kind.RING;
                        case AcceleratorParts.MOTOR_BLOCK -> AcceleratorParts.Kind.MOTOR;
                        case AcceleratorParts.SENSOR_BLOCK -> AcceleratorParts.Kind.SENSOR;
                        case AcceleratorParts.CONTROLLER_BLOCK -> AcceleratorParts.Kind.CONTROLLER;
                        case AcceleratorParts.COLLECTOR_BLOCK -> AcceleratorParts.Kind.TACHYON_COLLECTOR;
                        default -> AcceleratorParts.Kind.EMPTY;
                    };
                    rebuilt.set(p.x(), p.z(), k);
                }
                var sim = AcceleratorSimulation.simulate(rebuilt, AcceleratorConfig.DEFAULT,
                        AcceleratorSimulation.SimParams.forTarget(500, AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER));
                assertEquals(AcceleratorSimulation.Status.COLLIDED, sim.status(),
                        "Rotated/mirrored collider failed for " + rot + " / " + mir);
                assertTrue(sim.collisionEnergy() >= 500,
                        "Expected >= 500 J for " + rot + " / " + mir + ", got " + sim.collisionEnergy());
            }
        }
    }
}
