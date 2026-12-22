package com.justenoughoritech.accel;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Tick simulation of Oritech 1.2.13's AcceleratorParticleLogic on a planar track.
 * Assumes each motor can recharge between ticks and estimates random collector hits.
 */
public final class AcceleratorSimulation {
    public enum InjectionMode {
        /** Beam 1 ramps until reaching target speed, then opposing Beam 2 injects for immediate collision. */
        DELAYED_COLLIDER,
        /** All controllers inject at tick 0 (collides on first meeting). */
        SIMULTANEOUS_COLLIDER,
        /** Single beam orbits with switches bent until reaching target speed, then powers switches to eject. */
        SINGLE_BEAM_SWITCH,
        /** Single beam orbits in closed loop until reaching target speed or derailing. */
        SINGLE_BEAM_LOOP
    }

    public enum SwitchOverride {
        AUTO_AT_TARGET,
        ALWAYS_BENT,
        ALWAYS_STRAIGHT
    }

    public enum Status {
        COLLIDED,
        TARGET_REACHED,
        EJECTED_AT_TARGET,
        DERAILED_FAST,
        DERAILED_NO_GATE,
        STALLED_NO_MOTORS,
        TIMEOUT,
        INVALID_NO_CONTROLLER,
        INVALID_NO_ENTRY_RING
    }

    /** Exact replica of Oritech {@code AcceleratorParticleLogic.update()}: 1 tick = 1/20 second. */
    public static final float TICK_DELTA_TIME = 0.05f;

    /**
     * Realistic vanilla redstone + dropper propagation window (game ticks) for a co-located
     * Sensor → Comparator (2t) → Threshold Repeater (2t) → Dropper (4t) → Controller spawn (1t)
     * plus 1t Sensor BE flush and 2t lap/collision safety margin.
     */
    public static final int DEFAULT_REDSTONE_DELAY_TICKS = 12;

    public record SimParams(
            int targetSpeed,
            InjectionMode injectionMode,
            SwitchOverride switchOverride,
            boolean fullSpeedPerBeam,
            int maxTicks,
            int maxLaps,
            int redstoneDelayTicks,
            boolean quantizeToComparator
    ) {
        public SimParams(
                int targetSpeed,
                InjectionMode injectionMode,
                SwitchOverride switchOverride,
                boolean fullSpeedPerBeam,
                int maxTicks,
                int maxLaps
        ) {
            this(targetSpeed, injectionMode, switchOverride, fullSpeedPerBeam, maxTicks, maxLaps, 0, false);
        }

        public SimParams {
            targetSpeed = Math.clamp(targetSpeed, 1, AcceleratorConfig.MAX_DESIGN_TARGET);
            injectionMode = injectionMode == null ? InjectionMode.DELAYED_COLLIDER : injectionMode;
            switchOverride = switchOverride == null ? SwitchOverride.AUTO_AT_TARGET : switchOverride;
            maxTicks = Math.clamp(maxTicks, 1, 40_000);
            maxLaps = Math.max(0, maxLaps);
            redstoneDelayTicks = Math.clamp(redstoneDelayTicks, 0, 1200);
        }

        public static SimParams forTarget(int targetSpeed, InjectionMode mode) {
            return new SimParams(targetSpeed, mode, SwitchOverride.AUTO_AT_TARGET, false, 12_000, 0, 0, false);
        }

        public static SimParams realisticRedstone(
                int targetSpeed,
                InjectionMode mode,
                SwitchOverride switchOverride,
                boolean fullSpeedPerBeam,
                int maxTicks,
                int maxLaps,
                int redstoneDelayTicks
        ) {
            return new SimParams(targetSpeed, mode, switchOverride, fullSpeedPerBeam, maxTicks, maxLaps,
                    redstoneDelayTicks, true);
        }
    }

    public record ParticleDot(int controllerIndex, double x, double z, long velocity) {}

    public record Frame(int tick, List<ParticleDot> particles) {}

    public record Result(
            Status status,
            long peakSpeed,
            long collisionEnergy,
            int ticksElapsed,
            int lapsCompleted,
            long totalMotorRf,
            long peakSingleMotorRf,
            long peakMotorRfPerTick,
            boolean motorBufferExceeded,
            int maxSensorComparator,
            int targetSensorComparator,
            long estimatedTachyonRf,
            int tachyonRaysCaught,
            int tachyonMaxRange,
            BlockPos failureCell,
            BlockPos collisionCell,
            float failedBendDist,
            float requiredBendDist,
            List<Frame> frames
    ) {
        public double secondsElapsed() {
            return ticksElapsed / 20.0;
        }

        public double averageRfPerTick() {
            return ticksElapsed <= 0 ? 0.0 : (double) totalMotorRf / ticksElapsed;
        }

        public boolean singleTickMotorOverload(long motorCapacity) {
            return peakMotorRfPerTick > motorCapacity;
        }

        public boolean isSuccess(int targetSpeed) {
            return switch (status) {
                case COLLIDED -> collisionEnergy >= targetSpeed;
                case TARGET_REACHED, EJECTED_AT_TARGET -> peakSpeed >= targetSpeed;
                default -> false;
            };
        }
    }

    private static final class GateInfo {
        final int x, z;
        final AcceleratorParts.Kind kind;
        final Direction facing;
        final int baseBent;
        final boolean isSwitch;

        GateInfo(int x, int z, AcceleratorParts.Kind kind, Map<String, String> props) {
            this.x = x;
            this.z = z;
            this.kind = kind;
            this.facing = AcceleratorOrientationSolver.parseDirection(props.get("facing"), Direction.EAST);
            int bent = 0;
            try {
                if (props.containsKey("bent")) bent = Integer.parseInt(props.get("bent"));
            } catch (NumberFormatException ignored) {}
            this.baseBent = bent;
            this.isSwitch = kind == AcceleratorParts.Kind.SWITCH_RING;
        }
    }

    private static final class ControllerInfo {
        final int index;
        final int x, z;
        final Direction facing;
        final int entryX, entryZ;
        final int launchDx, launchDz;

        ControllerInfo(int index, int x, int z, Direction facing) {
            this.index = index;
            this.x = x;
            this.z = z;
            this.facing = facing;
            int[] entryOff = AcceleratorOrientationSolver.controllerEntryOffset(facing);
            this.entryX = x + entryOff[0];
            this.entryZ = z + entryOff[1];
            int[] launch = AcceleratorOrientationSolver.controllerLaunchVector(facing);
            this.launchDx = launch[0];
            this.launchDz = launch[1];
        }
    }

    private static final class SimParticle {
        final ControllerInfo owner;
        double posX, posZ;
        long velocity;
        int lastGateX, lastGateZ;
        int nextGateX, nextGateZ;
        float lastBendDist;
        float lastBendDist2;
        int laps;
        int gatesCrossed;
        boolean alive = true;

        SimParticle(ControllerInfo owner, int entryX, int entryZ, int nextX, int nextZ) {
            this.owner = owner;
            this.posX = entryX + 0.5;
            this.posZ = entryZ + 0.5;
            this.velocity = 1L;
            this.lastGateX = entryX;
            this.lastGateZ = entryZ;
            this.nextGateX = nextX;
            this.nextGateZ = nextZ;
            this.lastBendDist = 15_000.0f;
            this.lastBendDist2 = 15_000.0f;
        }
    }

    private AcceleratorSimulation() {}

    public static Result simulate(AcceleratorLayout layout, AcceleratorConfig config, SimParams params) {
        AcceleratorConfig cfg = config == null ? AcceleratorConfig.DEFAULT : config;
        SimParams p = params == null ? SimParams.forTarget(500, InjectionMode.DELAYED_COLLIDER) : params;
        int targetComp = AcceleratorConfig.guaranteedTriggerComparator(p.targetSpeed());

        if (layout == null) {
            return invalid(Status.INVALID_NO_CONTROLLER, targetComp);
        }

        int w = layout.width(), l = layout.length();
        var gates = new HashMap<Long, GateInfo>();
        var controllers = new ArrayList<ControllerInfo>();
        boolean hasCollectors = false;
        var solved = layout.solvedPropertiesMap(cfg.maxGateDist());

        for (int z = 0; z < l; z++) {
            for (int x = 0; x < w; x++) {
                AcceleratorParts.Kind k = layout.get(x, z);
                if (k == AcceleratorParts.Kind.EMPTY) continue;
                Map<String, String> props = solved.getOrDefault(AcceleratorLayout.pack(x, z), Map.of());
                GateInfo gate = new GateInfo(x, z, k, props);
                gates.put(AcceleratorLayout.pack(x, z), gate);
                if (k == AcceleratorParts.Kind.CONTROLLER) {
                    Direction f = AcceleratorOrientationSolver.parseDirection(props.get("facing"), Direction.NORTH);
                    controllers.add(new ControllerInfo(controllers.size(), x, z, f));
                } else if (k == AcceleratorParts.Kind.TACHYON_COLLECTOR) {
                    hasCollectors = true;
                }
            }
        }

        if (controllers.isEmpty()) {
            return invalid(Status.INVALID_NO_CONTROLLER, targetComp);
        }

        // Validate entry rings for controllers
        var validControllers = new ArrayList<ControllerInfo>();
        for (ControllerInfo c : controllers) {
            GateInfo entry = gates.get(AcceleratorLayout.pack(c.entryX, c.entryZ));
            if (entry != null && entry.kind.isRing()) {
                validControllers.add(c);
            }
        }
        if (validControllers.isEmpty()) {
            return invalid(Status.INVALID_NO_ENTRY_RING, targetComp);
        }

        // Choose effective injection mode
        InjectionMode mode = p.injectionMode();
        if ((mode == InjectionMode.DELAYED_COLLIDER || mode == InjectionMode.SIMULTANEOUS_COLLIDER)
                && validControllers.size() < 2) {
            mode = layout.count(AcceleratorParts.Kind.SWITCH_RING) > 0
                    ? InjectionMode.SINGLE_BEAM_SWITCH
                    : InjectionMode.SINGLE_BEAM_LOOP;
        }

        var active = new ArrayList<SimParticle>();
        boolean secondInjected = false;

        // Spawn initial particle(s)
        if (mode == InjectionMode.SIMULTANEOUS_COLLIDER) {
            for (ControllerInfo c : validControllers) {
                SimParticle sp = spawnParticle(c, gates, cfg);
                if (sp == null) {
                    return new Result(Status.DERAILED_NO_GATE, 1L, 0L, 0, 0, 0L, 0L, 0L, false,
                            0, targetComp, 0L, 0, 0, new BlockPos(c.entryX, 0, c.entryZ), null, 0f, 0f, List.of());
                }
                active.add(sp);
            }
            secondInjected = true;
        } else {
            ControllerInfo first = validControllers.getFirst();
            SimParticle sp = spawnParticle(first, gates, cfg);
            if (sp == null) {
                return new Result(Status.DERAILED_NO_GATE, 1L, 0L, 0, 0, 0L, 0L, 0L, false,
                        0, targetComp, 0L, 0, 0, new BlockPos(first.entryX, 0, first.entryZ), null, 0f, 0f, List.of());
            }
            active.add(sp);
        }

        long peakSpeed = 1L;
        long totalMotorRf = 0L;
        long peakSingleMotorRf = 0L;
        long peakMotorRfPerTick = 0L;
        boolean motorBufferExceeded = false;
        double maxSensorSpeed = 0.0;
        var motorRfByPos = new HashMap<Long, Long>();
        var tickMotorRfByPos = new HashMap<Long, Long>();
        var frames = new ArrayList<Frame>();
        var tickOccupied = new HashMap<Long, SimParticle>();

        long delayThreshold = p.fullSpeedPerBeam() ? p.targetSpeed() : Math.max(1L, p.targetSpeed() - 1L);
        boolean hasSensor = layout.count(AcceleratorParts.Kind.SENSOR) > 0;
        boolean useRedstoneTiming = (p.quantizeToComparator() || p.redstoneDelayTicks() > 0)
                && (mode == InjectionMode.DELAYED_COLLIDER
                || (mode == InjectionMode.SINGLE_BEAM_SWITCH && p.switchOverride() == SwitchOverride.AUTO_AT_TARGET));
        long baseThreshold = mode == InjectionMode.SINGLE_BEAM_SWITCH ? p.targetSpeed() : delayThreshold;
        long effectiveTriggerSpeed = p.quantizeToComparator()
                ? AcceleratorConfig.minSpeedForComparator(targetComp)
                : baseThreshold;
        int triggerTick = -1;
        int maxLaps = p.maxLaps();
        int maxTicks = p.maxTicks();
        int stallTicks = 0;
        long lastTickPeak = 1L;
        int frameStride = 1;

        // Record initial frame
        frames.add(snapshotFrame(0, active));

        for (int tick = 1; tick <= maxTicks; tick++) {
            tickOccupied.clear();
            tickMotorRfByPos.clear();

            if (useRedstoneTiming && triggerTick < 0 && (!p.quantizeToComparator() || !hasSensor)
                    && active.getFirst().velocity >= effectiveTriggerSpeed) {
                triggerTick = tick;
            }

            // Delayed collider: inject second beam once primary beam reaches threshold (and redstone delay completes)
            if (mode == InjectionMode.DELAYED_COLLIDER && !secondInjected && validControllers.size() >= 2) {
                boolean readyToInject = useRedstoneTiming
                        ? (triggerTick >= 0 && (tick - triggerTick) >= p.redstoneDelayTicks())
                        : (active.getFirst().velocity >= delayThreshold);
                if (readyToInject) {
                    ControllerInfo second = validControllers.get(1);
                    SimParticle sp2 = spawnParticle(second, gates, cfg);
                    if (sp2 == null) {
                        return new Result(Status.DERAILED_NO_GATE, peakSpeed, 0L, tick, maxLaps(active),
                                totalMotorRf, peakSingleMotorRf, peakMotorRfPerTick, motorBufferExceeded,
                                AcceleratorConfig.sensorComparatorOutput(maxSensorSpeed), targetComp,
                                0L, 0, 0, new BlockPos(second.entryX, 0, second.entryZ), null, 0f, 0f, List.copyOf(frames));
                    }
                    active.add(sp2);
                    secondInjected = true;
                }
            }

            boolean switchesPowered = switch (p.switchOverride()) {
                case ALWAYS_STRAIGHT -> true;
                case ALWAYS_BENT -> false;
                case AUTO_AT_TARGET -> mode == InjectionMode.SINGLE_BEAM_SWITCH && (useRedstoneTiming
                        ? (triggerTick >= 0 && (tick - triggerTick) >= p.redstoneDelayTicks())
                        : (peakSpeed >= p.targetSpeed()));
            };

            for (SimParticle sp : active) {
                if (!sp.alive) continue;
                float remaining = (float) sp.velocity * TICK_DELTA_TIME;
                SimParticle collidedWith = null;
                var sharedGates = new ArrayList<Long>();

                // Cap inner loop to prevent pathological zero-length infinite loops
                int safetySteps = 0;
                while (remaining > 0.001f && safetySteps++ < 20_000) {
                    double targetX = sp.nextGateX + 0.5;
                    double targetZ = sp.nextGateZ + 0.5;
                    double dx = targetX - sp.posX;
                    double dz = targetZ - sp.posZ;
                    double distToNext = Math.sqrt(dx * dx + dz * dz);
                    double step = Math.min(distToNext, remaining);
                    remaining -= step;

                    // Record gate occupancy & check collision (matching Oritech updateParticleCollision on lastGate & nextGate)
                    long lastKey = AcceleratorLayout.pack(sp.lastGateX, sp.lastGateZ);
                    SimParticle otherLast = recordAndCheckCollision(tickOccupied, lastKey, sp, sharedGates);
                    if (otherLast != null) collidedWith = otherLast;
                    long nextKey = AcceleratorLayout.pack(sp.nextGateX, sp.nextGateZ);
                    SimParticle otherNext = recordAndCheckCollision(tickOccupied, nextKey, sp, sharedGates);
                    if (otherNext != null) collidedWith = otherNext;

                    if (distToNext > 1e-6) {
                        sp.posX += (dx / distToNext) * step;
                        sp.posZ += (dz / distToNext) * step;
                    }
                    sp.lastBendDist += step;

                    if (step >= distToNext - 0.1f) {
                        int reachedX = sp.nextGateX;
                        int reachedZ = sp.nextGateZ;
                        int arrDx = Integer.compare(reachedX, sp.lastGateX);
                        int arrDz = Integer.compare(reachedZ, sp.lastGateZ);

                        GateInfo reachedGate = gates.get(AcceleratorLayout.pack(reachedX, reachedZ));
                        if (reachedGate == null) {
                            if (collidedWith != null) {
                                return buildCollision(sp, collidedWith, sharedGates, tick, active, totalMotorRf,
                                        peakSingleMotorRf, peakMotorRfPerTick, motorBufferExceeded, maxSensorSpeed, targetComp,
                                        gates, hasCollectors, cfg, frames);
                            }
                            return new Result(Status.DERAILED_NO_GATE, peakSpeed, 0L, tick, maxLaps(active),
                                    totalMotorRf, peakSingleMotorRf, peakMotorRfPerTick, motorBufferExceeded,
                                    AcceleratorConfig.sensorComparatorOutput(maxSensorSpeed), targetComp,
                                    0L, 0, 0, new BlockPos(reachedX, 0, reachedZ), null, 0f, 0f, List.copyOf(frames));
                        }

                        int[] exitDir = exitDirection(reachedGate, arrDx, arrDz, switchesPowered);
                        int[] nextGate = findNextGate(gates, w, l, reachedX, reachedZ, exitDir[0], exitDir[1],
                                cfg.maxGateDistanceFor((float) sp.velocity));

                        if (nextGate == null) {
                            if (collidedWith != null) {
                                return buildCollision(sp, collidedWith, sharedGates, tick, active, totalMotorRf,
                                        peakSingleMotorRf, peakMotorRfPerTick, motorBufferExceeded, maxSensorSpeed, targetComp,
                                        gates, hasCollectors, cfg, frames);
                            }
                            if (mode == InjectionMode.SINGLE_BEAM_SWITCH && switchesPowered && sp.velocity >= p.targetSpeed()) {
                                frames.add(snapshotFrame(tick, active));
                                return new Result(Status.EJECTED_AT_TARGET, Math.max(peakSpeed, sp.velocity), 0L,
                                        tick, maxLaps(active), totalMotorRf, peakSingleMotorRf, peakMotorRfPerTick, motorBufferExceeded,
                                        AcceleratorConfig.sensorComparatorOutput(maxSensorSpeed), targetComp,
                                        0L, 0, 0, null, new BlockPos(reachedX, 0, reachedZ), 0f, 0f, List.copyOf(frames));
                            }
                            return new Result(Status.DERAILED_NO_GATE, peakSpeed, 0L, tick, maxLaps(active),
                                    totalMotorRf, peakSingleMotorRf, peakMotorRfPerTick, motorBufferExceeded,
                                    AcceleratorConfig.sensorComparatorOutput(maxSensorSpeed), targetComp,
                                    0L, 0, 0, new BlockPos(reachedX, 0, reachedZ), null, 0f, 0f, List.copyOf(frames));
                        }

                        boolean bent = (arrDx != exitDir[0] || arrDz != exitDir[1]);
                        if (bent) {
                            float bendDist = cfg.particleBendDistance(sp.lastBendDist, sp.lastBendDist2);
                            float reqBend = cfg.requiredBendDistanceFor((float) sp.velocity);
                            if (bendDist <= reqBend) {
                                if (collidedWith != null) {
                                    return buildCollision(sp, collidedWith, sharedGates, tick, active, totalMotorRf,
                                            peakSingleMotorRf, peakMotorRfPerTick, motorBufferExceeded, maxSensorSpeed, targetComp,
                                            gates, hasCollectors, cfg, frames);
                                }
                                return new Result(Status.DERAILED_FAST, peakSpeed, 0L, tick, maxLaps(active),
                                        totalMotorRf, peakSingleMotorRf, peakMotorRfPerTick, motorBufferExceeded,
                                        AcceleratorConfig.sensorComparatorOutput(maxSensorSpeed), targetComp,
                                        0L, 0, 0, new BlockPos(reachedX, 0, reachedZ), null,
                                        bendDist, reqBend, List.copyOf(frames));
                            }
                            sp.lastBendDist2 = sp.lastBendDist;
                            sp.lastBendDist = 0f;
                        }

                        // Motor & sensor interactions
                        if (reachedGate.kind == AcceleratorParts.Kind.MOTOR) {
                            long cost = sp.velocity * cfg.accelerationRfCost();
                            long mKey = AcceleratorLayout.pack(reachedX, reachedZ);
                            long mTick = tickMotorRfByPos.getOrDefault(mKey, 0L) + cost;
                            if (mTick > peakMotorRfPerTick) peakMotorRfPerTick = mTick;
                            if (mTick <= cfg.motorRfCapacity()) {
                                tickMotorRfByPos.put(mKey, mTick);
                                totalMotorRf += cost;
                                long mTotal = motorRfByPos.merge(mKey, cost, Long::sum);
                                if (mTotal > peakSingleMotorRf) peakSingleMotorRf = mTotal;
                                if (mTotal > cfg.motorRfCapacity()) motorBufferExceeded = true;
                                sp.velocity += 1L;
                                if (sp.velocity > peakSpeed) peakSpeed = sp.velocity;
                            } else {
                                motorBufferExceeded = true;
                            }
                            if (mode == InjectionMode.SINGLE_BEAM_SWITCH
                                    && p.switchOverride() == SwitchOverride.AUTO_AT_TARGET
                                    && !useRedstoneTiming
                                    && peakSpeed >= p.targetSpeed()) {
                                switchesPowered = true;
                            }
                        } else if (reachedGate.kind == AcceleratorParts.Kind.SENSOR) {
                            if (sp.velocity > maxSensorSpeed) maxSensorSpeed = sp.velocity;
                            if (useRedstoneTiming && p.quantizeToComparator() && sp.owner.index == 0
                                    && triggerTick < 0 && sp.velocity >= effectiveTriggerSpeed) {
                                triggerTick = tick;
                                if (mode == InjectionMode.SINGLE_BEAM_SWITCH
                                        && p.switchOverride() == SwitchOverride.AUTO_AT_TARGET
                                        && p.redstoneDelayTicks() == 0) {
                                    switchesPowered = true;
                                }
                            }
                        }

                        sp.gatesCrossed++;
                        if (reachedX == sp.owner.entryX && reachedZ == sp.owner.entryZ && sp.gatesCrossed > 2) {
                            sp.laps++;
                        }

                        sp.lastGateX = reachedX;
                        sp.lastGateZ = reachedZ;
                        sp.nextGateX = nextGate[0];
                        sp.nextGateZ = nextGate[1];
                    }
                }

                if (collidedWith != null) {
                    return buildCollision(sp, collidedWith, sharedGates, tick, active, totalMotorRf,
                            peakSingleMotorRf, peakMotorRfPerTick, motorBufferExceeded, maxSensorSpeed, targetComp,
                            gates, hasCollectors, cfg, frames);
                }
            }

            if (tick % frameStride == 0) {
                frames.add(snapshotFrame(tick, active));
                if (frames.size() >= 360) {
                    var thinned = new ArrayList<Frame>(184);
                    for (int i = 0; i < frames.size(); i += 2) {
                        thinned.add(frames.get(i));
                    }
                    frames = thinned;
                    frameStride *= 2;
                }
            }

            if (mode == InjectionMode.SINGLE_BEAM_LOOP && peakSpeed >= p.targetSpeed()) {
                if (frames.isEmpty() || frames.getLast().tick() != tick) frames.add(snapshotFrame(tick, active));
                return new Result(Status.TARGET_REACHED, peakSpeed, 0L, tick, maxLaps(active),
                        totalMotorRf, peakSingleMotorRf, peakMotorRfPerTick, motorBufferExceeded,
                        AcceleratorConfig.sensorComparatorOutput(maxSensorSpeed), targetComp,
                        0L, 0, 0, null, null, 0f, 0f, List.copyOf(frames));
            }

            if (maxLaps > 0 && maxLaps(active) >= maxLaps) {
                return new Result(
                        mode == InjectionMode.SINGLE_BEAM_LOOP && peakSpeed >= p.targetSpeed()
                                ? Status.TARGET_REACHED : Status.TIMEOUT,
                        peakSpeed, 0L, tick, maxLaps(active), totalMotorRf, peakSingleMotorRf, peakMotorRfPerTick, motorBufferExceeded,
                        AcceleratorConfig.sensorComparatorOutput(maxSensorSpeed), targetComp,
                        0L, 0, 0, null, null, 0f, 0f, List.copyOf(frames));
            }

            // Detect stalled ring with no motors (no speed gain over 200 ticks & completed >= 2 laps)
            if (peakSpeed == lastTickPeak) {
                stallTicks++;
                if (stallTicks > 200 && maxLaps(active) >= 2 && peakSpeed < p.targetSpeed()) {
                    return new Result(Status.STALLED_NO_MOTORS, peakSpeed, 0L, tick, maxLaps(active),
                            totalMotorRf, peakSingleMotorRf, peakMotorRfPerTick, motorBufferExceeded,
                            AcceleratorConfig.sensorComparatorOutput(maxSensorSpeed), targetComp,
                            0L, 0, 0, null, null, 0f, 0f, List.copyOf(frames));
                }
            } else {
                lastTickPeak = peakSpeed;
                stallTicks = 0;
            }
        }

        return new Result(Status.TIMEOUT, peakSpeed, 0L, maxTicks, maxLaps(active),
                totalMotorRf, peakSingleMotorRf, peakMotorRfPerTick, motorBufferExceeded,
                AcceleratorConfig.sensorComparatorOutput(maxSensorSpeed), targetComp,
                0L, 0, 0, null, null, 0f, 0f, List.copyOf(frames));
    }

    private static Result invalid(Status status, int targetComp) {
        return new Result(status, 0L, 0L, 0, 0, 0L, 0L, 0L, false, 0, targetComp, 0L, 0, 0, null, null, 0f, 0f, List.of());
    }

    private static SimParticle spawnParticle(ControllerInfo ctrl, Map<Long, GateInfo> gates, AcceleratorConfig cfg) {
        int[] next = findNextGate(gates, Integer.MAX_VALUE, Integer.MAX_VALUE,
                ctrl.entryX, ctrl.entryZ, ctrl.launchDx, ctrl.launchDz, cfg.maxGateDistanceFor(1.0f));
        if (next == null) return null;
        return new SimParticle(ctrl, ctrl.entryX, ctrl.entryZ, next[0], next[1]);
    }

    private static SimParticle recordAndCheckCollision(Map<Long, SimParticle> occupied, long gateKey,
                                                       SimParticle self, List<Long> sharedGates) {
        SimParticle existing = occupied.putIfAbsent(gateKey, self);
        if (existing != null && existing.owner.index != self.owner.index
                && (sharedGates.isEmpty() || sharedGates.getLast() != gateKey)) {
            sharedGates.add(gateKey);
            return existing;
        }
        return null;
    }

    private static Result buildCollision(
            SimParticle p1, SimParticle p2, List<Long> sharedGates, int tick, List<SimParticle> active,
            long totalMotorRf, long peakSingleMotorRf, long peakMotorRfPerTick, boolean motorBufferExceeded,
            double maxSensorSpeed, int targetComp, Map<Long, GateInfo> gates, boolean hasCollectors,
            AcceleratorConfig cfg, List<Frame> frames
    ) {
        long collisionEnergy = p1.velocity + p2.velocity;
        long peak = Math.max(p1.velocity, p2.velocity);
        // Oritech averages the two central gate centers for an even number of shared gates.
        long first = sharedGates.get((sharedGates.size() - 1) / 2);
        long last = sharedGates.get(sharedGates.size() / 2);
        double colX = ((int) (first >> 32) + (int) (last >> 32) + 1) * 0.5;
        double colZ = ((int) first + (int) last + 1) * 0.5;
        BlockPos collisionPos = BlockPos.containing(colX, 0, colZ);

        int rayCount = AcceleratorConfig.tachyonRayCount(collisionEnergy);
        int maxRange = AcceleratorConfig.tachyonMaxRange(collisionEnergy);
        long totalTachyonRf = cfg.totalTachyonCollisionRf(collisionEnergy);
        int raysCaught = 0;
        long recoveredRf = 0L;
        if (hasCollectors && rayCount > 0 && maxRange > 0) {
            long rfPerRay = totalTachyonRf / rayCount;
            // Use a repeatable sample of the game's random 3D rays for the preview.
            var random = new java.util.Random(0L);
            var collectorStored = new HashMap<GateInfo, Long>();
            for (int r = 0; r < rayCount; r++) {
                double dx = random.nextFloat() * maxRange * 2 - maxRange;
                double dy = random.nextFloat() * maxRange * 2 - maxRange;
                double dz = random.nextFloat() * maxRange * 2 - maxRange;
                double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (length == 0) continue;
                for (float step = 0; step < maxRange; step += 0.3f) {
                    double scale = (1.2 + step) / length;
                    double y = 0.5 + dy * scale;
                    if (y < 0 || y >= 1) break; // All collectors are in the track plane.
                    int x = (int) Math.floor(colX + dx * scale);
                    int z = (int) Math.floor(colZ + dz * scale);
                    GateInfo hit = gates.get(AcceleratorLayout.pack(x, z));
                    if (hit == null || hit.kind.isTrackGate()) continue;
                    if (hit.kind == AcceleratorParts.Kind.TACHYON_COLLECTOR) {
                        raysCaught++;
                        long stored = collectorStored.getOrDefault(hit, 0L);
                        long gain = Math.min(cfg.collectorEnergyStorage() - stored, rfPerRay);
                        collectorStored.put(hit, stored + gain);
                        recoveredRf += gain;
                    }
                    break;
                }
            }
        }

        frames.add(snapshotFrame(tick, active));
        return new Result(Status.COLLIDED, peak, collisionEnergy, tick, maxLaps(active),
                totalMotorRf, peakSingleMotorRf, peakMotorRfPerTick, motorBufferExceeded,
                AcceleratorConfig.sensorComparatorOutput(maxSensorSpeed), targetComp,
                recoveredRf, raysCaught, maxRange, null, collisionPos, 0f, 0f, List.copyOf(frames));
    }

    private static int maxLaps(List<SimParticle> active) {
        int m = 0;
        for (SimParticle sp : active) if (sp.laps > m) m = sp.laps;
        return m;
    }

    private static Frame snapshotFrame(int tick, List<SimParticle> active) {
        var dots = new ArrayList<ParticleDot>(active.size());
        for (SimParticle sp : active) {
            dots.add(new ParticleDot(sp.owner.index, sp.posX, sp.posZ, sp.velocity));
        }
        return new Frame(tick, List.copyOf(dots));
    }

    /** Exact replica of Oritech {@code AcceleratorParticleLogic.getGateExitDirection}. */
    static int[] exitDirection(GateInfo gate, int arrDx, int arrDz, boolean switchPowered) {
        if (gate.kind == AcceleratorParts.Kind.MOTOR || gate.kind == AcceleratorParts.Kind.SENSOR) {
            return new int[]{ arrDx, arrDz };
        }
        int fx = gate.facing.getStepX();
        int fz = gate.facing.getStepZ();
        // A powered switch retains its diagonal entrance even when its exit is straight.
        if ((arrDx != 0 && arrDz != 0) || (arrDx == -fx && arrDz == -fz)) {
            return new int[]{ -fx, -fz };
        }
        if (gate.baseBent == 0 || (gate.isSwitch && switchPowered)) {
            return new int[]{ arrDx, arrDz };
        }
        Direction side = gate.baseBent == 1 ? gate.facing.getClockWise() : gate.facing.getCounterClockWise();
        return new int[]{ fx + side.getStepX(), fz + side.getStepZ() };
    }

    /**
     * Exact extra game ticks contributed by embedded Plug-and-Play repeaters beyond the single baseline
     * 1-redstone-tick (2 game-tick) threshold repeater included in {@link #DEFAULT_REDSTONE_DELAY_TICKS}.
     * Active only for targets above the Level-15 sensor ceiling ({@code > 15,001}).
     */
    public static int extraRepeaterDelayGameTicks(AcceleratorLayout layout, int targetSpeed) {
        if (layout == null || !layout.hasRedstone() || targetSpeed <= AcceleratorConfig.minSpeedForComparator(15)) {
            return 0;
        }
        int totalRepeaterGameTicks = 0;
        for (var p : layout.extraPlacements()) {
            if ("minecraft:repeater".equals(p.blockId())) {
                int delay = 1;
                String raw = p.properties().get("delay");
                if (raw != null) {
                    try {
                        delay = Math.clamp(Integer.parseInt(raw), 1, 4);
                    } catch (NumberFormatException ignored) {}
                }
                totalRepeaterGameTicks += delay * 2;
            }
        }
        return Math.max(0, totalRepeaterGameTicks - 2);
    }

    /**
     * Analytical post-Level-15 extra redstone delay (even game ticks) needed for a beam triggering at
     * {@code 15,001 m/s} (Comparator Lv.15 ceiling) to finish accelerating up to {@code targetSpeed}.
     */
    public static int estimatePost15kExtraGameTicks(AcceleratorLayout layout, AcceleratorConfig config, int targetSpeed) {
        int lv15Min = AcceleratorConfig.minSpeedForComparator(15);
        if (layout == null || targetSpeed <= lv15Min) return 0;
        int motors = layout.count(AcceleratorParts.Kind.MOTOR);
        if (motors <= 0) return 0;
        AcceleratorConfig cfg = config == null ? AcceleratorConfig.DEFAULT : config;
        double perim = estimateLoopPerimeter(layout, cfg);
        double goalVel = targetSpeed * 1.04;
        int totalNeeded = (int) Math.ceil((perim / (TICK_DELTA_TIME * motors)) * Math.log(goalVel / (double) lv15Min));
        int rawExtra = Math.max(0, totalNeeded - DEFAULT_REDSTONE_DELAY_TICKS);
        int evenExtra = ((rawExtra + 1) / 2) * 2;
        return Math.clamp(evenExtra, 0, 1000);
    }

    static double estimateLoopPerimeter(AcceleratorLayout layout, AcceleratorConfig cfg) {
        int w = layout.width(), l = layout.length();
        var gates = new HashMap<Long, GateInfo>();
        ControllerInfo firstCtrl = null;
        var solved = layout.solvedPropertiesMap(cfg.maxGateDist());
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (int z = 0; z < l; z++) {
            for (int x = 0; x < w; x++) {
                AcceleratorParts.Kind k = layout.get(x, z);
                if (k == AcceleratorParts.Kind.EMPTY) continue;
                Map<String, String> props = solved.getOrDefault(AcceleratorLayout.pack(x, z), Map.of());
                gates.put(AcceleratorLayout.pack(x, z), new GateInfo(x, z, k, props));
                if (k.isTrackGate()) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (z < minZ) minZ = z;
                    if (z > maxZ) maxZ = z;
                } else if (k == AcceleratorParts.Kind.CONTROLLER && firstCtrl == null) {
                    Direction f = AcceleratorOrientationSolver.parseDirection(props.get("facing"), Direction.NORTH);
                    firstCtrl = new ControllerInfo(0, x, z, f);
                }
            }
        }
        if (firstCtrl != null) {
            GateInfo entry = gates.get(AcceleratorLayout.pack(firstCtrl.entryX, firstCtrl.entryZ));
            if (entry != null && entry.kind.isRing()) {
                float scanMax = Math.max(2.0f, (float) cfg.maxGateDist());
                int curX = firstCtrl.entryX, curZ = firstCtrl.entryZ;
                int dirX = firstCtrl.launchDx, dirZ = firstCtrl.launchDz;
                double total = 0.0;
                for (int step = 0; step < 512; step++) {
                    int[] next = findNextGate(gates, w, l, curX, curZ, dirX, dirZ, scanMax);
                    if (next == null) break;
                    total += Math.hypot(next[0] - curX, next[1] - curZ);
                    int arrDx = Integer.compare(next[0], curX);
                    int arrDz = Integer.compare(next[1], curZ);
                    curX = next[0];
                    curZ = next[1];
                    if (curX == firstCtrl.entryX && curZ == firstCtrl.entryZ && step >= 2) {
                        return Math.max(8.0, total);
                    }
                    GateInfo g = gates.get(AcceleratorLayout.pack(curX, curZ));
                    if (g == null) break;
                    int[] exit = exitDirection(g, arrDx, arrDz, false);
                    dirX = exit[0];
                    dirZ = exit[1];
                }
            }
        }
        if (minX <= maxX && minZ <= maxZ) {
            return Math.max(16.0, 2.0 * ((maxX - minX) + (maxZ - minZ)));
        }
        return 32.0;
    }

    private static int[] findNextGate(Map<Long, GateInfo> gates, int width, int length,
                                      int startX, int startZ, int dirX, int dirZ, float maxDist) {
        if (dirX == 0 && dirZ == 0) return null;
        // findNextGate counts offsets along the direction vector, including diagonal offsets.
        for (int step = 1; step <= maxDist; step++) {
            int nx = startX + dirX * step;
            int nz = startZ + dirZ * step;
            if (nx < 0 || nz < 0 || nx >= width || nz >= length) break;
            GateInfo gate = gates.get(AcceleratorLayout.pack(nx, nz));
            if (gate == null) continue;
            if (!gate.kind.isTrackGate()) return null;
            if (!gate.kind.isRing() || acceptsRingEntry(gate.facing, gate.baseBent, gate.isSwitch, dirX, dirZ))
                return new int[]{ nx, nz };
        }
        return null;
    }

    static boolean acceptsRingEntry(Direction facing, int bent, boolean isSwitch, int dx, int dz) {
        int fx = facing.getStepX(), fz = facing.getStepZ();
        if (dx == fx && dz == fz) return true;
        if ((isSwitch || bent == 0) && dx == -fx && dz == -fz) return true;
        if (bent == 0) return false;
        Direction side = bent == 1 ? facing.getClockWise() : facing.getCounterClockWise();
        return dx == -fx - side.getStepX() && dz == -fz - side.getStepZ();
    }
}
