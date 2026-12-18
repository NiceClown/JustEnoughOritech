package com.justenoughoritech.accel;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Pure redstone & automation setup analyzer for any {@link AcceleratorLayout}.
 * Computes exact Speed Sensor comparator thresholds (verified against Oritech's
 * {@code AcceleratorSensorBlockEntity.getComparatorOutput()}), vanilla calibration methods
 * (dust length, compare/subtract side reference, 15-page lectern), key block coordinates,
 * and motor power feed diagnostics.
 */
public final class AcceleratorRedstoneGuide {
    public record ComparatorRow(int level, int minSpeed, int maxSpeed) {
        public boolean openEnded() { return maxSpeed == Integer.MAX_VALUE; }
    }

    public record ControllerPoint(BlockPos cell, Direction facing, boolean launchesCcw) {}

    public record Guide(
            AcceleratorSimulation.InjectionMode effectiveMode,
            int targetSpeed,
            boolean isEnergyRecipe,
            ControllerPoint controller1,
            ControllerPoint controller2,
            BlockPos sensorCell,
            BlockPos switchRingCell,
            int motorCount,
            int collectorCount,
            int triggerComparatorLevel,
            int triggerMinSpeed,
            int directComparatorLevel,
            int dustCountBeforeRepeater,
            int subtractSideSignal,
            int lecternPageOf15,
            boolean canUseRedstoneBlockDirect,
            boolean needsPostMaxDelay,
            int recommendedExtraRepeaters,
            long totalRf,
            double avgRfPerTick,
            long peakSingleMotorRf,
            long peakMotorRfPerTick,
            long motorBufferCapacity,
            boolean needsContinuousMotorPower,
            boolean singleTickMotorOverload
    ) {
        /** Backward-compatible 24-arg constructor without recommendedExtraRepeaters. */
        public Guide(
                AcceleratorSimulation.InjectionMode effectiveMode,
                int targetSpeed,
                boolean isEnergyRecipe,
                ControllerPoint controller1,
                ControllerPoint controller2,
                BlockPos sensorCell,
                BlockPos switchRingCell,
                int motorCount,
                int collectorCount,
                int triggerComparatorLevel,
                int triggerMinSpeed,
                int directComparatorLevel,
                int dustCountBeforeRepeater,
                int subtractSideSignal,
                int lecternPageOf15,
                boolean canUseRedstoneBlockDirect,
                boolean needsPostMaxDelay,
                long totalRf,
                double avgRfPerTick,
                long peakSingleMotorRf,
                long peakMotorRfPerTick,
                long motorBufferCapacity,
                boolean needsContinuousMotorPower,
                boolean singleTickMotorOverload
        ) {
            this(effectiveMode, targetSpeed, isEnergyRecipe, controller1, controller2, sensorCell, switchRingCell,
                    motorCount, collectorCount, triggerComparatorLevel, triggerMinSpeed, directComparatorLevel,
                    dustCountBeforeRepeater, subtractSideSignal, lecternPageOf15, canUseRedstoneBlockDirect,
                    needsPostMaxDelay, needsPostMaxDelay ? 1 : 0, totalRf, avgRfPerTick, peakSingleMotorRf,
                    peakMotorRfPerTick, motorBufferCapacity, needsContinuousMotorPower, singleTickMotorOverload);
        }
        public boolean hasController1() { return controller1 != null; }
        public boolean hasController2() { return controller2 != null; }
        public boolean hasSensor() { return sensorCell != null; }
        public boolean hasSwitchRing() { return switchRingCell != null; }

        /** Whether this mode relies on a Speed Sensor + Comparator threshold trigger. */
        public boolean usesSpeedTrigger() {
            return effectiveMode == AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER
                    || effectiveMode == AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH;
        }
    }

    public static final List<ComparatorRow> LEVEL_TABLE = buildTable();

    private AcceleratorRedstoneGuide() {}

    private static List<ComparatorRow> buildTable() {
        var rows = new ArrayList<ComparatorRow>(15);
        for (int lvl = 1; lvl <= 15; lvl++) {
            rows.add(new ComparatorRow(
                    lvl,
                    AcceleratorConfig.minSpeedForComparator(lvl),
                    AcceleratorConfig.maxSpeedForComparator(lvl)
            ));
        }
        return List.copyOf(rows);
    }

    public static Guide analyze(
            AcceleratorLayout layout,
            AcceleratorSimulation.Result sim,
            AcceleratorSimulation.InjectionMode requestedMode,
            int targetSpeed,
            boolean isEnergyRecipe,
            AcceleratorConfig config
    ) {
        AcceleratorConfig cfg = config == null ? AcceleratorConfig.DEFAULT : config;
        int target = Math.max(1, targetSpeed);

        ControllerPoint ctrl1 = null;
        ControllerPoint ctrl2 = null;
        BlockPos sensor = null;
        BlockPos switchRing = null;
        int motors = 0;
        int collectors = 0;

        if (layout != null && layout.totalBlocks() > 0) {
            Map<Long, Map<String, String>> solved = layout.solvedPropertiesMap(cfg.maxGateDist());
            int w = layout.width(), l = layout.length();
            double midX = w * 0.5, midZ = l * 0.5;
            for (int z = 0; z < l; z++) {
                for (int x = 0; x < w; x++) {
                    AcceleratorParts.Kind k = layout.get(x, z);
                    if (k == AcceleratorParts.Kind.EMPTY) continue;
                    switch (k) {
                        case CONTROLLER -> {
                            Map<String, String> props = solved.getOrDefault(AcceleratorLayout.pack(x, z), Map.of());
                            Direction facing = AcceleratorOrientationSolver.parseDirection(props.get("facing"), Direction.NORTH);
                            int[] launch = AcceleratorOrientationSolver.controllerLaunchVector(facing);
                            // Cross product of (pos - center) x launch determines CCW vs CW in XZ screen plane
                            double rx = (x + 0.5) - midX;
                            double rz = (z + 0.5) - midZ;
                            boolean ccw = (rx * launch[1] - rz * launch[0]) < 0.0;
                            var pt = new ControllerPoint(new BlockPos(x, 0, z), facing, ccw);
                            if (ctrl1 == null) ctrl1 = pt;
                            else if (ctrl2 == null) ctrl2 = pt;
                        }
                        case SENSOR -> {
                            // Prefer a cardinal straight-arm sensor (has cardinal track neighbors, easy to attach a Comparator!)
                            boolean cardinal = hasCardinalTrackNeighbor(layout, x, z);
                            if (sensor == null || (cardinal && !hasCardinalTrackNeighbor(layout, sensor.getX(), sensor.getZ()))) {
                                sensor = new BlockPos(x, 0, z);
                            }
                        }
                        case SWITCH_RING -> {
                            if (switchRing == null) switchRing = new BlockPos(x, 0, z);
                        }
                        case MOTOR -> motors++;
                        case TACHYON_COLLECTOR -> collectors++;
                        default -> {}
                    }
                }
            }
        }

        AcceleratorSimulation.InjectionMode mode = requestedMode == null
                ? AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER : requestedMode;
        if ((mode == AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER
                || mode == AcceleratorSimulation.InjectionMode.SIMULTANEOUS_COLLIDER)
                && ctrl2 == null) {
            mode = switchRing != null
                    ? AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH
                    : AcceleratorSimulation.InjectionMode.SINGLE_BEAM_LOOP;
        }

        int triggerLvl = AcceleratorConfig.guaranteedTriggerComparator(target);
        int triggerMinSpeed = AcceleratorConfig.minSpeedForComparator(triggerLvl);
        int directLvl = AcceleratorConfig.sensorComparatorOutput(target);
        // Vanilla dust attenuation: Dust #1 gets signal S, Dust #N gets S - (N - 1).
        // A Repeater after N dust powers ON iff S - (N - 1) >= 1 <=> S >= N.
        // Thus guaranteeing S >= triggerLvl requires exactly N = triggerLvl dust blocks for all levels 1..15.
        int dustCount = triggerLvl;
        int subtractSide = Math.max(0, triggerLvl - 1);
        int lecternPage = Math.clamp(triggerLvl, 1, 15);
        boolean redstoneBlockDirect = triggerLvl == 15;
        boolean postMaxDelay = target > AcceleratorConfig.minSpeedForComparator(15);
        int extraTicks = postMaxDelay
                ? AcceleratorSimulation.estimatePost15kExtraGameTicks(layout, cfg, target)
                : 0;
        int recommendedExtraRepeaters = postMaxDelay
                ? Math.max(1, (extraTicks + 7) / 8)
                : 0;

        long totalRf = sim != null ? sim.totalMotorRf() : 0L;
        double avgRf = sim != null ? sim.averageRfPerTick() : 0.0;
        long peakSingle = sim != null ? sim.peakSingleMotorRf() : 0L;
        long peakPerTick = sim != null ? sim.peakMotorRfPerTick() : 0L;
        long cap = cfg.motorRfCapacity();
        boolean needsContinuous = peakSingle > cap;
        boolean singleTickOverload = peakPerTick > cap;

        return new Guide(
                mode, target, isEnergyRecipe,
                ctrl1, ctrl2, sensor, switchRing,
                motors, collectors,
                triggerLvl, triggerMinSpeed, directLvl,
                dustCount, subtractSide, lecternPage,
                redstoneBlockDirect, postMaxDelay, recommendedExtraRepeaters,
                totalRf, avgRf, peakSingle, peakPerTick, cap,
                needsContinuous, singleTickOverload
        );
    }

    private static boolean hasCardinalTrackNeighbor(AcceleratorLayout layout, int x, int z) {
        return layout.get(x - 1, z).isTrackGate() || layout.get(x + 1, z).isTrackGate()
                || layout.get(x, z - 1).isTrackGate() || layout.get(x, z + 1).isTrackGate();
    }

    /** Transforms a 0-based layout cell into Minecraft world coordinates for a locked projection anchor. */
    public static BlockPos toWorldPos(BlockPos cell, BlockPos origin, Rotation rotation, int width, int length) {
        if (cell == null || origin == null) return null;
        Rotation rot = rotation == null ? Rotation.NONE : rotation;
        int x = cell.getX(), z = cell.getZ();
        int tx, tz;
        switch (rot) {
            case CLOCKWISE_90 -> { tx = length - 1 - z; tz = x; }
            case CLOCKWISE_180 -> { tx = width - 1 - x; tz = length - 1 - z; }
            case COUNTERCLOCKWISE_90 -> { tx = z; tz = width - 1 - x; }
            default -> { tx = x; tz = z; }
        }
        return origin.offset(tx, cell.getY(), tz);
    }
}
