package com.justenoughoritech.printer;

import com.justenoughoritech.accel.AcceleratorParts;
import com.justenoughoritech.sim.ReactorLayout;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Shared {@link BlockState} resolver, world-state matcher (with Oritech switch-ring &amp; symmetric-axis
 * equivalence), and Oritech {@code AcceleratorParticleLogic.resetNearbyCache} notifier.
 */
public final class PlacementStates {
    private static final Set<String> ORIENTABLE_BLOCKS = Set.of(
            AcceleratorParts.RING_BLOCK,
            AcceleratorParts.MOTOR_BLOCK,
            AcceleratorParts.SENSOR_BLOCK,
            AcceleratorParts.CONTROLLER_BLOCK,
            AcceleratorParts.COLLECTOR_BLOCK,
            ReactorLayout.CONTROLLER,
            ReactorLayout.ENERGY_PORT,
            "minecraft:dropper",
            "minecraft:comparator",
            "minecraft:repeater",
            "minecraft:stone_button"
    );

    private static volatile boolean cacheResetLookupDone;
    private static volatile Method resetNearbyCacheMethod;

    private PlacementStates() {}

    public static boolean isOrientableBlock(String blockId) {
        return blockId != null && ORIENTABLE_BLOCKS.contains(blockId);
    }

    /** Resolves the exact target {@link BlockState} for a placement (reactor shell or accelerator track). */
    public static BlockState resolveState(Block block, ReactorLayout.Placement plan,
                                          int reactorBuildWidth, boolean isReactor) {
        BlockState state = block.defaultBlockState();
        if (plan != null && !plan.properties().isEmpty()) {
            return applyProperties(state, plan.properties());
        }
        if (isReactor && plan != null
                && (ReactorLayout.CONTROLLER.equals(plan.blockId()) || ReactorLayout.ENERGY_PORT.equals(plan.blockId()))) {
            Direction facing = ReactorLayout.wallFacing(plan, reactorBuildWidth);
            if (state.hasProperty(BlockStateProperties.FACING)) {
                return state.setValue(BlockStateProperties.FACING, facing);
            }
            if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
                return state.setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
            }
        }
        return state;
    }

    /** A switch placed in a powered cell may not get a neighbor change until power falls. */
    static Map<String, String> adjustForRedstone(Level level, BlockPos pos, String blockId, Map<String, String> props) {
        if (AcceleratorParts.RING_BLOCK.equals(blockId) && "0".equals(props.get("redstone_state"))
                && level.hasNeighborSignal(pos)) {
            return poweredSwitch(props);
        }
        return props;
    }

    static Map<String, String> poweredSwitch(Map<String, String> props) {
        String bend = props.get("bent");
        if (!"1".equals(bend) && !"2".equals(bend)) return props;
        var adjusted = new HashMap<>(props);
        adjusted.put("redstone_state", bend);
        adjusted.put("bent", "0");
        return adjusted;
    }

    /** Applies string-serialized blockstate properties safely onto {@code base}. */
    public static BlockState applyProperties(BlockState base, Map<String, String> properties) {
        if (base == null || properties == null || properties.isEmpty()) return base;
        BlockState state = base;
        for (Property<?> prop : state.getProperties()) {
            String valueStr = properties.get(prop.getName());
            if (valueStr == null) continue;
            state = applySingle(state, prop, valueStr);
        }
        return state;
    }

    private static <T extends Comparable<T>> BlockState applySingle(BlockState state, Property<T> prop, String valueStr) {
        Optional<T> parsed = prop.getValue(valueStr);
        return parsed.map(v -> state.setValue(prop, v)).orElse(state);
    }

    /**
     * Checks whether {@code actual} matches {@code plan} (including Oritech switch-ring redstone toggle
     * equivalence and symmetric bidirectional straight ring / motor / sensor facings).
     */
    public static boolean matchesWorldState(BlockState actual, Block expectedBlock, ReactorLayout.Placement plan) {
        if (actual == null || expectedBlock == null || !actual.is(expectedBlock)) return false;
        if (plan == null || plan.properties().isEmpty()) return true;

        var actualMap = new HashMap<String, String>();
        for (Property<?> prop : actual.getProperties()) {
            actualMap.put(prop.getName(), propertyValueName(actual, prop));
        }
        return matchesProperties(plan.blockId(), actualMap, plan.properties());
    }

    /** Pure string-map matcher (also testable without Minecraft block bootstrap). */
    public static boolean matchesProperties(String blockId, Map<String, String> actual, Map<String, String> expected) {
        if (expected == null || expected.isEmpty()) return true;
        if (actual == null) return false;

        if (AcceleratorParts.RING_BLOCK.equals(blockId)) {
            String expFacing = expected.get("facing");
            String expBent = expected.get("bent");
            String expRs = expected.get("redstone_state");
            String actFacing = actual.get("facing");
            String actBent = actual.get("bent");
            String actRs = actual.get("redstone_state");

            // Redstone switch ring (unpowered: bent=B, redstone_state=0; powered: bent=0, redstone_state=B)
            if ("0".equals(expRs) && ("1".equals(expBent) || "2".equals(expBent))) {
                if (!expFacing.equals(actFacing)) return false;
                boolean unpoweredMatch = expBent.equals(actBent) && "0".equals(actRs);
                boolean poweredMatch = "0".equals(actBent) && expBent.equals(actRs);
                return unpoweredMatch || poweredMatch;
            }
            // Normal straight ring: east/west equivalent on X-axis, north/south equivalent on Z-axis
            if ("0".equals(expBent) && "3".equals(expRs)) {
                return "0".equals(actBent) && "3".equals(actRs) && sameAxis(expFacing, actFacing);
            }
            // Normal 45° bent ring: exact facing, bent, and redstone_state=3
            return java.util.Objects.equals(expFacing, actFacing)
                    && java.util.Objects.equals(expBent, actBent)
                    && java.util.Objects.equals(expRs, actRs);
        }

        if (AcceleratorParts.MOTOR_BLOCK.equals(blockId) || AcceleratorParts.SENSOR_BLOCK.equals(blockId)) {
            String expFacing = expected.get("facing");
            String actFacing = actual.get("facing");
            return expFacing == null || sameAxis(expFacing, actFacing);
        }

        if ("minecraft:redstone_wire".equals(blockId)) {
            return true;
        }
        if ("minecraft:dropper".equals(blockId)) {
            String expFacing = expected.get("facing");
            return expFacing == null || expFacing.equals(actual.get("facing"));
        }
        if ("minecraft:comparator".equals(blockId)) {
            String expFacing = expected.get("facing");
            String expMode = expected.get("mode");
            return (expFacing == null || expFacing.equals(actual.get("facing")))
                    && (expMode == null || expMode.equals(actual.get("mode")));
        }
        if ("minecraft:repeater".equals(blockId)) {
            String expFacing = expected.get("facing");
            String expDelay = expected.get("delay");
            return (expFacing == null || expFacing.equals(actual.get("facing")))
                    && (expDelay == null || expDelay.equals(actual.get("delay")));
        }
        if ("minecraft:stone_button".equals(blockId)) {
            String expFace = expected.get("face");
            String expFacing = expected.get("facing");
            if (expFace != null && !expFace.equals(actual.get("face"))) return false;
            return expFacing == null || "floor".equals(expFace) || "ceiling".equals(expFace)
                    || expFacing.equals(actual.get("facing"));
        }

        for (var entry : expected.entrySet()) {
            if (!entry.getValue().equals(actual.get(entry.getKey()))) return false;
        }
        return true;
    }

    private static boolean sameAxis(String a, String b) {
        if (a == null || b == null) return false;
        if (a.equals(b)) return true;
        return ("east".equals(a) && "west".equals(b))
                || ("west".equals(a) && "east".equals(b))
                || ("north".equals(a) && "south".equals(b))
                || ("south".equals(a) && "north".equals(b));
    }

    private static <T extends Comparable<T>> String propertyValueName(BlockState state, Property<T> prop) {
        return prop.getName(state.getValue(prop));
    }

    /** Reflectively clears Oritech's static {@code AcceleratorParticleLogic} gate cache around {@code pos}. */
    public static void resetAcceleratorCache(BlockPos pos) {
        if (pos == null) return;
        if (!cacheResetLookupDone) {
            cacheResetLookupDone = true;
            try {
                Class<?> logic = Class.forName("rearth.oritech.block.entity.accelerator.AcceleratorParticleLogic");
                resetNearbyCacheMethod = logic.getMethod("resetNearbyCache", BlockPos.class);
            } catch (ReflectiveOperationException | LinkageError ignored) {
                resetNearbyCacheMethod = null;
            }
        }
        Method m = resetNearbyCacheMethod;
        if (m != null) {
            try {
                m.invoke(null, pos);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
            }
        }
    }
}
