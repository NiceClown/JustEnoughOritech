package com.justenoughoritech.accel;

import com.justenoughoritech.sim.ReactorLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Constraint-driven Particle Accelerator Auto-Designer.
 * Generates chamfered octagonal collider rings or switch-ring exit beams with co-located
 * {@code C1} / {@code C2} / {@code Sensor} stations, models real Comparator quantization and
 * vanilla redstone propagation latency, optionally embeds a complete Plug-and-Play vanilla
 * redstone circuit, and verifies every winning candidate through {@link AcceleratorSimulation#simulate}.
 */
public final class AcceleratorDesigner {
    public enum GoalMode {
        COLLISION_RECIPE,
        BLACK_HOLE,
        END_PORTAL,
        NETHER_PORTAL,
        CUSTOM_SPEED;

        /** True for 2-controller head-on collision goals measured in Joules (recipes, End Portal, Nether Portal). */
        public boolean isCollisionGoal() {
            return this == COLLISION_RECIPE || this == END_PORTAL || this == NETHER_PORTAL;
        }

        /** Fixed Input A item IDs for hardcoded Oritech portal collisions (empty for recipes/beams). */
        public List<String> fixedInputAIds() {
            return switch (this) {
                case END_PORTAL -> List.of("minecraft:ender_pearl");
                case NETHER_PORTAL -> List.of("minecraft:fire_charge");
                default -> List.of();
            };
        }

        /** Fixed Input B item IDs for hardcoded Oritech portal collisions (empty for recipes/beams). */
        public List<String> fixedInputBIds() {
            return fixedInputAIds();
        }
    }

    public enum InjectionPlan {
        /** Compact single-ring collider: Beam 1 ramps to target, then Beam 2 injects. */
        AUTO_DELAYED,
        /** Both beams inject simultaneously at tick 0 (requires massive half-lap motor count for high J). */
        SIMULTANEOUS,
        /** Single controller + redstone switch ring with straight exit spout. */
        SWITCH_EJECTOR
    }

    public enum Priority {
        BALANCED,
        COMPACT,
        FAST_RAMP,
        LOW_COST
    }

    public record Request(
            GoalMode goalMode,
            int targetValue,
            InjectionPlan injectionPlan,
            int maxRampTicks,
            int maxLaps,
            int maxMotors,
            int maxFootprint,
            Priority priority,
            boolean includeSensor,
            boolean includeTachyonCollectors,
            boolean includeRedstone
    ) {
        /** Backward-compatible 10-arg constructor without Plug-and-Play vanilla redstone. */
        public Request(
                GoalMode goalMode,
                int targetValue,
                InjectionPlan injectionPlan,
                int maxRampTicks,
                int maxLaps,
                int maxMotors,
                int maxFootprint,
                Priority priority,
                boolean includeSensor,
                boolean includeTachyonCollectors
        ) {
            this(goalMode, targetValue, injectionPlan, maxRampTicks, maxLaps, maxMotors, maxFootprint,
                    priority, includeSensor, includeTachyonCollectors, false);
        }

        public Request {
            goalMode = goalMode == null ? GoalMode.COLLISION_RECIPE : goalMode;
            targetValue = Math.clamp(targetValue, 1, AcceleratorConfig.MAX_DESIGN_TARGET);
            injectionPlan = injectionPlan == null ? defaultPlan(goalMode) : injectionPlan;
            maxRampTicks = Math.max(0, maxRampTicks);
            maxLaps = Math.max(0, maxLaps);
            maxMotors = Math.max(0, maxMotors);
            maxFootprint = Math.clamp(maxFootprint <= 0 ? 64 : maxFootprint, 7, AcceleratorLayout.MAX_DIM);
            priority = priority == null ? Priority.BALANCED : priority;
            if (includeRedstone && injectionPlan != InjectionPlan.SIMULTANEOUS) {
                includeSensor = true;
            }
        }

        public static InjectionPlan defaultPlan(GoalMode mode) {
            if (mode == null) return InjectionPlan.AUTO_DELAYED;
            return switch (mode) {
                case BLACK_HOLE -> InjectionPlan.SWITCH_EJECTOR;
                case COLLISION_RECIPE, END_PORTAL, NETHER_PORTAL, CUSTOM_SPEED -> InjectionPlan.AUTO_DELAYED;
            };
        }

        public static Request endPortalCollider(AcceleratorConfig cfg, boolean plugAndPlay) {
            int energy = (cfg == null ? AcceleratorConfig.DEFAULT : cfg).requiredEndPortalEnergy();
            return new Request(GoalMode.END_PORTAL, energy, InjectionPlan.AUTO_DELAYED,
                    0, 0, 0, 64, Priority.BALANCED, true, false, plugAndPlay);
        }

        public static Request netherPortalCollider(AcceleratorConfig cfg, boolean plugAndPlay) {
            int energy = (cfg == null ? AcceleratorConfig.DEFAULT : cfg).requiredNetherPortalEnergy();
            return new Request(GoalMode.NETHER_PORTAL, energy, InjectionPlan.AUTO_DELAYED,
                    0, 0, 0, 64, Priority.BALANCED, true, false, plugAndPlay);
        }

        public static Request compactCollider(int targetEnergy) {
            return new Request(GoalMode.COLLISION_RECIPE, targetEnergy, InjectionPlan.AUTO_DELAYED,
                    0, 0, 0, 64, Priority.COMPACT, true, false, false);
        }

        public static Request plugAndPlayCollider(int targetEnergy) {
            return new Request(GoalMode.COLLISION_RECIPE, targetEnergy, InjectionPlan.AUTO_DELAYED,
                    0, 0, 0, 64, Priority.BALANCED, true, false, true);
        }

        public static Request switchEjector(GoalMode mode, int targetSpeed, boolean collectors) {
            return new Request(mode, targetSpeed, InjectionPlan.SWITCH_EJECTOR,
                    0, 0, 0, 96, Priority.BALANCED, true, collectors, false);
        }

        public static Request plugAndPlaySwitchEjector(GoalMode mode, int targetSpeed, boolean collectors) {
            return new Request(mode, targetSpeed, InjectionPlan.SWITCH_EJECTOR,
                    0, 0, 0, 96, Priority.BALANCED, true, collectors, true);
        }
    }

    public record FeasibilityEstimate(
            int minRingWidth,
            int minRingLength,
            double minBendDist,
            double theoreticalMinSeconds,
            double practicalMinSeconds,
            boolean timeImpossible,
            boolean footprintImpossible
    ) {}

    public record Result(
            AcceleratorLayout layout,
            AcceleratorSimulation.Result simulation,
            boolean exactConstraintsMet,
            String statusKey,
            int straightArm,
            int diagonalSteps,
            int motorCount,
            boolean timeLimitMissed,
            int requestedMaxTicks,
            boolean lapsLimitMissed,
            boolean motorsLimitMissed,
            boolean footprintLimitMissed
    ) {}

    private AcceleratorDesigner() {}

    private static long effectiveTriggerVelocity(Request req) {
        int target = req.targetValue();
        if (req.injectionPlan() == InjectionPlan.SIMULTANEOUS) {
            return Math.max(2L, (target + 1L) / 2L);
        }
        if (req.includeSensor()) {
            int trigLvl = AcceleratorConfig.guaranteedTriggerComparator(target);
            return Math.max((long) target, AcceleratorConfig.minSpeedForComparator(trigLvl));
        }
        return target;
    }

    private static int redstoneExtraWidth(Request req) {
        if (!req.includeRedstone()) return 0;
        if (req.injectionPlan() == InjectionPlan.AUTO_DELAYED) {
            // West outer channel margin: 3 blocks for direct strip, up to 7 for compact hairpin
            return 5;
        }
        return 0;
    }

    private static int redstoneExtraLength(Request req) {
        if (!req.includeRedstone()) return 1; // +1 row at top for outer Controller 1
        return switch (req.injectionPlan()) {
            case AUTO_DELAYED -> 0; // C1 sits inside Top arm, no extra top row needed
            case SWITCH_EJECTOR -> 6; // +1 top row for C1 + up to 5 South rows for redstone filter
            case SIMULTANEOUS -> 1; // +1 top row for outer C1
        };
    }

    /** Fast analytical lower-bound estimator for live Auto-Design UI feedback (real 0.05s/tick Oritech physics). */
    public static FeasibilityEstimate estimateFeasibility(Request request, AcceleratorConfig config) {
        AcceleratorConfig cfg = config == null ? AcceleratorConfig.DEFAULT : config;
        Request req = request == null ? Request.compactCollider(500) : request;
        boolean ejector = req.injectionPlan() == InjectionPlan.SWITCH_EJECTOR;
        long triggerVel = effectiveTriggerVelocity(req);
        boolean post15k = req.targetValue() > AcceleratorConfig.minSpeedForComparator(15);
        double reqBend = cfg.requiredBendDistanceFor((float) (triggerVel * (post15k ? 1.10 : 1.07)));
        int minArmS = req.includeRedstone() ? 5 : 3;
        int extraW = redstoneExtraWidth(req);
        int extraL = redstoneExtraLength(req);

        int minD = ejector ? 2 : 1;
        int minOuterW = Integer.MAX_VALUE;
        int minOuterL = Integer.MAX_VALUE;
        double bestPracticalSec = Double.POSITIVE_INFINITY;
        double harmonic = harmonicApprox(triggerVel);

        int maxAllowedRing = Math.max(5, Math.min(req.maxFootprint() - Math.max(extraW, extraL), AcceleratorLayout.MAX_DIM - 8));
        for (int d = minD; d <= 48; d++) {
            int s = Math.max(minArmS, minStraightForBend(d, d * Math.sqrt(2.0), reqBend, cfg));
            int ringSize = s + 2 * d;
            int ow = ringSize + extraW;
            int ol = ringSize + extraL;
            if (ow <= AcceleratorLayout.MAX_DIM && ol <= AcceleratorLayout.MAX_DIM
                    && (long) ow * ol < (long) minOuterW * Math.max(1, minOuterL)) {
                minOuterW = ow;
                minOuterL = ol;
            }
            if (ringSize <= maxAllowedRing) {
                for (int testS : new int[]{ s, Math.max(s, maxAllowedRing - 2 * d) }) {
                    int maxM = countTotalMotorSlots(testS, d, ejector, req.includeSensor());
                    int effectiveM = req.maxMotors() > 0 ? Math.min(req.maxMotors(), maxM) : maxM;
                    if (req.includeSensor() && req.injectionPlan() != InjectionPlan.SIMULTANEOUS) {
                        int safeDelayWin = post15k ? 6 : AcceleratorSimulation.DEFAULT_REDSTONE_DELAY_TICKS;
                        int safeM = maxDelaySafeMotors(testS, d, triggerVel, safeDelayWin, cfg);
                        effectiveM = Math.max(1, Math.min(effectiveM, safeM));
                    }
                    if (effectiveM < 1) effectiveM = 1;
                    double perim = 4.0 * Math.max(1, testS - 1) + 4.0 * Math.sqrt(2.0) * d;
                    double estSec = (perim / effectiveM) * harmonic * 0.92;
                    if (estSec < bestPracticalSec) bestPracticalSec = estSec;
                }
            }
        }
        if (minOuterW == Integer.MAX_VALUE) {
            minOuterW = 7 + extraW;
            minOuterL = 8 + extraL;
        }
        double theoreticalMinSec = 0.90 * harmonic;
        if (!Double.isFinite(bestPracticalSec)) {
            double perim = 4.0 * Math.max(3, minOuterW - 2) + 4.0 * Math.sqrt(2.0);
            int maxM = Math.max(1, countTotalMotorSlots(Math.max(3, minOuterW - 4), 2, ejector, req.includeSensor()));
            bestPracticalSec = Math.max(theoreticalMinSec, (perim / maxM) * harmonic * 0.92);
        } else {
            bestPracticalSec = Math.max(theoreticalMinSec, bestPracticalSec);
        }

        boolean footprintImpossible = minOuterW > req.maxFootprint() || minOuterL > req.maxFootprint();
        boolean timeImpossible = req.maxRampTicks() > 0 && (req.maxRampTicks() / 20.0) < bestPracticalSec * 0.90;
        return new FeasibilityEstimate(
                minOuterW, minOuterL, cfg.requiredBendDistanceFor((float) triggerVel),
                theoreticalMinSec, bestPracticalSec, timeImpossible, footprintImpossible);
    }

    private static double harmonicApprox(long n) {
        if (n <= 1L) return 0.0;
        if (n <= 32L) {
            double sum = 0.0;
            for (long i = 1L; i < n; i++) sum += 1.0 / i;
            return sum;
        }
        return Math.log(n - 1.0) + 0.5772156649 + 0.5 / (n - 1.0);
    }

    /** Analytical upper bound on motor count whose exponential overshoot over {@code delayTicks} stays below corner bend limit. */
    static int maxDelaySafeMotors(int s, int d, long triggerVel, int delayTicks, AcceleratorConfig cfg) {
        if (delayTicks <= 0 || triggerVel <= 1L) return Integer.MAX_VALUE;
        double armDist = Math.max(1.0, s - 1.0);
        double diagDist = d * Math.sqrt(2.0);
        double ringBend = cfg.particleBendDistance((float) armDist, (float) diagDist);
        double maxBendVel = Math.pow(ringBend * cfg.bendFactor(), 2.0) * 0.96;
        if (maxBendVel <= triggerVel) return 1;
        double perim = 4.0 * armDist + 4.0 * diagDist;
        double safe = (perim / (AcceleratorSimulation.TICK_DELTA_TIME * delayTicks)) * Math.log(maxBendVel / triggerVel);
        return Math.max(1, (int) Math.floor(safe));
    }

    public static Result design(Request request, AcceleratorConfig config) {
        return design(request, config, null);
    }

    public static Result design(Request request, AcceleratorConfig config, AtomicBoolean cancelled) {
        AcceleratorConfig cfg = config == null ? AcceleratorConfig.DEFAULT : config;
        Request req = request == null ? Request.compactCollider(500) : request;

        int target = req.targetValue();
        boolean ejector = req.injectionPlan() == InjectionPlan.SWITCH_EJECTOR;
        boolean simultaneous = req.injectionPlan() == InjectionPlan.SIMULTANEOUS;
        boolean realisticRedstone = req.includeSensor() && !simultaneous;

        long triggerVel = effectiveTriggerVelocity(req);
        boolean post15k = target > AcceleratorConfig.minSpeedForComparator(15);
        // Base bend requirement with 7% margin above quantized trigger velocity (10% above Lv.15 ceiling for repeater quantization)
        double reqBend = cfg.requiredBendDistanceFor((float) (triggerVel * (post15k ? 1.10 : 1.07)));
        int minArmS = req.includeRedstone() ? 5 : 3;

        AcceleratorSimulation.InjectionMode simMode = switch (req.injectionPlan()) {
            case AUTO_DELAYED -> AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER;
            case SIMULTANEOUS -> AcceleratorSimulation.InjectionMode.SIMULTANEOUS_COLLIDER;
            case SWITCH_EJECTOR -> AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH;
        };

        int extraWidth = redstoneExtraWidth(req);
        int extraLength = redstoneExtraLength(req);
        int maxRingDim = Math.min(req.maxFootprint() - Math.max(extraWidth, extraLength), AcceleratorLayout.MAX_DIM - Math.max(extraWidth, extraLength) - 2);
        if (maxRingDim < 5) maxRingDim = 5;

        record Candidate(AcceleratorLayout layout, AcceleratorSimulation.Result sim,
                         int s, int d, int motors, boolean exact, double score) {}

        Candidate bestExact = null;
        Candidate bestFallback = null;

        int minD = ejector ? 2 : 1;
        int maxD = Math.min(maxRingDim / 2 - 1, 48);
        int evaluated = 0;

        for (int d = minD; d <= Math.max(minD, maxD); d++) {
            if (cancelled != null && cancelled.get()) break;
            double diagLen = d * Math.sqrt(2.0);
            int maxS = maxRingDim - 2 * d;
            if (maxS < minArmS) break;

            int minS = Math.max(minArmS, minStraightForBend(d, diagLen, reqBend, cfg));
            if (minS > maxS) continue;

            var sSamples = new ArrayList<Integer>();
            sSamples.add(minS);
            if (minS + 2 <= maxS) sSamples.add(minS + 2);
            if (minS + 4 <= maxS) sSamples.add(minS + 4);
            for (int step = 8; minS + step <= maxS; step = Math.max(step + 6, (int) (step * 1.4))) {
                sSamples.add(minS + step);
            }
            if (!sSamples.contains(maxS) && maxS > minS) sSamples.add(maxS);

            for (int s : sSamples) {
                if (cancelled != null && cancelled.get()) break;
                int ringSize = s + 2 * d;

                int mandatoryDiagGuides = d >= 3 ? 4 * ((d - 1) / 2) : 0;
                int straightMotorSlots = countStraightMotorSlots(s, ejector, req.includeSensor());
                int maxAvailMotors = countTotalMotorSlots(s, d, ejector, req.includeSensor());
                int motorCap = req.maxMotors() > 0 ? Math.min(req.maxMotors(), maxAvailMotors) : maxAvailMotors;
                if (motorCap < 1) motorCap = 1;

                int baseDelayTicks = realisticRedstone ? AcceleratorSimulation.DEFAULT_REDSTONE_DELAY_TICKS : 0;
                int safeDelayWindow = post15k ? 6 : baseDelayTicks;
                int safeDelayMotors = realisticRedstone
                        ? maxDelaySafeMotors(s, d, triggerVel, safeDelayWindow, cfg)
                        : motorCap;

                var motorCounts = chooseMotorSamples(target, triggerVel, ringSize, d,
                        mandatoryDiagGuides, straightMotorSlots, motorCap, safeDelayMotors, req);

                for (int motors : motorCounts) {
                    if (cancelled != null && cancelled.get()) break;
                    if (++evaluated > 260 && bestExact != null) break;

                    AcceleratorLayout layout = buildOctagon(s, d, motors, req, cfg);
                    if (layout.width() > req.maxFootprint() || layout.length() > req.maxFootprint()) continue;

                    int extraDelayTicks = computeExtraPost15kDelayTicks(layout, cfg, target);
                    int simTickCap = req.maxRampTicks() > 0 ? Math.max(req.maxRampTicks() + 2_000, 12_000) : 16_000;
                    var simParams = new AcceleratorSimulation.SimParams(
                            target, simMode, AcceleratorSimulation.SwitchOverride.AUTO_AT_TARGET,
                            false, Math.min(36_000, simTickCap), 0,
                            baseDelayTicks + extraDelayTicks, realisticRedstone);
                    AcceleratorSimulation.Result sim = AcceleratorSimulation.simulate(layout, cfg, simParams);

                    boolean achieved = sim.isSuccess(target);
                    boolean timeOk = req.maxRampTicks() == 0 || sim.ticksElapsed() <= req.maxRampTicks();
                    boolean lapsOk = req.maxLaps() == 0 || sim.lapsCompleted() <= req.maxLaps();
                    boolean motorsOk = req.maxMotors() == 0 || layout.count(AcceleratorParts.Kind.MOTOR) <= req.maxMotors();
                    boolean bufferOk = !sim.singleTickMotorOverload(cfg.motorRfCapacity());
                    boolean exact = achieved && timeOk && lapsOk && motorsOk && bufferOk;

                    double score = scoreCandidate(layout, sim, req.priority(), achieved, timeOk, lapsOk, motorsOk, bufferOk);
                    var cand = new Candidate(layout, sim, s, d, layout.count(AcceleratorParts.Kind.MOTOR), exact, score);

                    if (exact) {
                        if (bestExact == null || cand.score() < bestExact.score()) {
                            bestExact = cand;
                        }
                    } else if (achieved) {
                        if (bestFallback == null || cand.score() < bestFallback.score()) {
                            bestFallback = cand;
                        }
                    } else if (bestFallback == null && bestExact == null) {
                        bestFallback = cand;
                    }
                }
            }
        }

        Candidate winner = bestExact != null ? bestExact : bestFallback;
        if (winner == null) {
            var fallback = buildPhysicsMinimumFallback(req, cfg, triggerVel, reqBend, simMode, ejector, realisticRedstone);
            boolean timeMissed = req.maxRampTicks() > 0 && fallback.sim().ticksElapsed() > req.maxRampTicks();
            boolean lapsMissed = req.maxLaps() > 0 && fallback.sim().lapsCompleted() > req.maxLaps();
            boolean motorsMissed = req.maxMotors() > 0 && fallback.motors() > req.maxMotors();
            return new Result(fallback.layout(), fallback.sim(), false,
                    "gui.just_enough_oritech.accel.design_footprint_tight",
                    fallback.s(), fallback.d(), fallback.motors(),
                    timeMissed, req.maxRampTicks(), lapsMissed, motorsMissed, true);
        }

        boolean timeMissed = req.maxRampTicks() > 0 && winner.sim().ticksElapsed() > req.maxRampTicks();
        boolean lapsMissed = req.maxLaps() > 0 && winner.sim().lapsCompleted() > req.maxLaps();
        boolean motorsMissed = req.maxMotors() > 0 && winner.motors() > req.maxMotors();
        boolean footprintMissed = winner.layout().width() > req.maxFootprint()
                || winner.layout().length() > req.maxFootprint();

        String statusKey;
        if (winner.exact()) {
            statusKey = "gui.just_enough_oritech.accel.design_ok";
        } else if (!winner.sim().isSuccess(target)) {
            statusKey = "gui.just_enough_oritech.accel.design_unmet";
        } else if (timeMissed) {
            statusKey = "gui.just_enough_oritech.accel.design_time_impossible";
        } else if (winner.sim().singleTickMotorOverload(cfg.motorRfCapacity())) {
            statusKey = "gui.just_enough_oritech.accel.design_buffer_warn";
        } else {
            statusKey = "gui.just_enough_oritech.accel.design_partial";
        }

        return new Result(winner.layout(), winner.sim(), winner.exact(), statusKey,
                winner.s(), winner.d(), winner.motors(),
                timeMissed, req.maxRampTicks(), lapsMissed, motorsMissed, footprintMissed);
    }

    private static int computeExtraPost15kDelayTicks(AcceleratorLayout layout, AcceleratorConfig cfg, int target) {
        if (layout == null || target <= AcceleratorConfig.minSpeedForComparator(15)) return 0;
        if (layout.hasRedstone()) {
            return AcceleratorSimulation.extraRepeaterDelayGameTicks(layout, target);
        }
        return AcceleratorSimulation.estimatePost15kExtraGameTicks(layout, cfg, target);
    }

    private static int estimatePost15kTotalRsTicks(int s, int effectiveD, int estMotors, int target) {
        int lv15Min = AcceleratorConfig.minSpeedForComparator(15);
        if (target <= lv15Min || estMotors <= 0) return 1;
        double perim = 4.0 * Math.max(1, s - 1) + 4.0 * Math.sqrt(2.0) * effectiveD;
        int totalNeeded = (int) Math.ceil(
                (perim / (AcceleratorSimulation.TICK_DELTA_TIME * estMotors)) * Math.log((target * 1.04) / (double) lv15Min));
        int rawExtra = Math.max(0, totalNeeded - AcceleratorSimulation.DEFAULT_REDSTONE_DELAY_TICKS);
        int extraTicks = ((rawExtra + 1) / 2) * 2;
        return Math.max(1, 1 + extraTicks / 2);
    }

    private static int[] distributeRepeaterDelays(int totalRsTicks, int count) {
        int n = Math.max(1, count);
        int rem = Math.clamp(totalRsTicks, n, n * 4);
        var delays = new int[n];
        for (int i = 0; i < n; i++) {
            int left = n - 1 - i;
            int d = Math.clamp(rem - left, 1, 4);
            delays[i] = d;
            rem -= d;
        }
        return delays;
    }

    private static int minStraightForBend(int d, double diagLen, double reqBend, AcceleratorConfig cfg) {
        if (cfg.bendTripleMin()) {
            if (4.0 * diagLen >= reqBend) {
                return Math.max(3, (int) Math.ceil((reqBend - diagLen) / 3.0) + 1);
            }
            return Math.max(3, (int) Math.ceil(reqBend - 3.0 * diagLen) + 1);
        } else {
            return Math.max(3, (int) Math.ceil(reqBend - diagLen) + 1);
        }
    }

    private static int countStraightMotorSlots(int s, boolean ejector, boolean includeSensor) {
        int perArm = Math.max(0, s - 2);
        int reserved = ejector ? (includeSensor ? 2 : 1) : (includeSensor ? 3 : 2);
        return Math.max(1, 4 * perArm - reserved);
    }

    private static int countTotalMotorSlots(int s, int d, boolean ejector, boolean includeSensor) {
        int straight = countStraightMotorSlots(s, ejector, includeSensor);
        int diagSlots = d >= 2 ? 4 * (d - 1) : 0;
        return Math.max(1, straight + diagSlots);
    }

    private static List<Integer> chooseMotorSamples(int target, long peakBeamVelocity, int ringSize, int d,
                                                    int diagGuides, int straightSlots, int motorCap,
                                                    int safeDelayMotors, Request req) {
        var set = new java.util.TreeSet<Integer>();
        int minM = Math.max(1, Math.min(motorCap, diagGuides > 0 ? diagGuides : 1));
        set.add(minM);
        set.add(motorCap);
        int straightPlusGuides = Math.min(motorCap, Math.max(minM, straightSlots + diagGuides));
        set.add(straightPlusGuides);

        // Always sample the analytical maximum delay-safe motor sweet spot (and small steps around it)
        if (safeDelayMotors < motorCap) {
            int sm = Math.clamp(safeDelayMotors, minM, motorCap);
            set.add(sm);
            if (sm - 2 >= minM) set.add(sm - 2);
            if (sm - 4 >= minM) set.add(sm - 4);
            if (sm + 2 <= motorCap) set.add(sm + 2);
            int halfSafe = Math.max(minM, sm / 2);
            set.add(halfSafe);
        }

        if (req.maxLaps() > 0) {
            int needed = (int) Math.ceil(Math.max(1.0, peakBeamVelocity - 1.0) / req.maxLaps());
            if (needed >= minM && needed <= motorCap) set.add(needed);
            if (needed + 4 <= motorCap) set.add(Math.max(minM, needed + 4));
        }
        if (req.maxRampTicks() > 0) {
            double perim = 4.0 * Math.max(1, ringSize - 2.0 * d - 1.0) + 4.0 * Math.sqrt(2.0) * d;
            double harmonic = harmonicApprox(peakBeamVelocity);
            int needed = (int) Math.ceil((20.0 * perim * harmonic) / Math.max(1.0, req.maxRampTicks()));
            if (needed >= minM && needed <= motorCap) set.add(needed);
            if (needed * 2 <= motorCap) set.add(Math.max(minM, needed * 2));
        }
        int q1 = Math.max(minM, motorCap / 4);
        int mid = Math.max(minM, motorCap / 2);
        int q3 = Math.max(minM, (motorCap * 3) / 4);
        set.add(Math.min(motorCap, q1));
        set.add(Math.min(motorCap, mid));
        set.add(Math.min(motorCap, q3));
        return List.copyOf(set);
    }

    private static double scoreCandidate(AcceleratorLayout layout, AcceleratorSimulation.Result sim,
                                         Priority priority, boolean achieved, boolean timeOk,
                                         boolean lapsOk, boolean motorsOk, boolean bufferOk) {
        double penalty = 0.0;
        if (!achieved) penalty += 1_000_000.0;
        if (!timeOk) penalty += 50_000.0 + sim.ticksElapsed() * 45.0;
        if (!lapsOk) penalty += 50_000.0 + sim.lapsCompleted() * 20.0;
        if (!motorsOk) penalty += 50_000.0;
        if (!bufferOk) penalty += 20_000.0;

        double area = layout.width() * (double) layout.length();
        double ticks = sim.ticksElapsed();
        double blocks = layout.totalBlocks();
        double motors = layout.count(AcceleratorParts.Kind.MOTOR);

        return penalty + switch (priority) {
            case COMPACT -> area * 12.0 + ticks * 0.25 + motors * 1.5;
            case FAST_RAMP -> ticks * 24.0 + area * 0.8 + motors * 0.5;
            case LOW_COST -> (blocks + motors * 5.0) * 10.0 + area * 2.0 + ticks * 0.1;
            case BALANCED -> area * 3.0 + ticks * 2.0 + motors * 6.0;
        };
    }

    private static CandidateRecord buildPhysicsMinimumFallback(
            Request req, AcceleratorConfig cfg, long triggerVel, double reqBend,
            AcceleratorSimulation.InjectionMode simMode, boolean ejector, boolean realisticRedstone
    ) {
        int minArmS = req.includeRedstone() ? 5 : 3;
        int bestS = minArmS, bestD = 2;
        int bestOuter = Integer.MAX_VALUE;
        int minD = ejector ? 2 : 1;
        int extraMargin = Math.max(redstoneExtraWidth(req), redstoneExtraLength(req));
        for (int d = minD; d <= 48; d++) {
            int s = Math.max(minArmS, minStraightForBend(d, d * Math.sqrt(2.0), reqBend, cfg));
            int outer = s + 2 * d + extraMargin;
            if (outer <= AcceleratorLayout.MAX_DIM && outer < bestOuter) {
                bestOuter = outer;
                bestS = s;
                bestD = d;
            }
        }
        int delayTicks = realisticRedstone ? AcceleratorSimulation.DEFAULT_REDSTONE_DELAY_TICKS : 0;
        boolean post15k = req.targetValue() > AcceleratorConfig.minSpeedForComparator(15);
        int safeDelayWindow = post15k ? 6 : delayTicks;
        AcceleratorLayout bestLayout = null;
        AcceleratorSimulation.Result bestSim = null;
        int finalS = bestS;
        for (int pad = 0; pad <= 8; pad += 2) {
            int testS = bestS + pad;
            if (testS + 2 * bestD + extraMargin > AcceleratorLayout.MAX_DIM) break;
            int totalSlots = countTotalMotorSlots(testS, bestD, ejector, req.includeSensor());
            int safeM = realisticRedstone ? maxDelaySafeMotors(testS, bestD, triggerVel, safeDelayWindow, cfg) : totalSlots;
            int motors = req.maxRampTicks() > 0
                    ? Math.min(totalSlots, safeM)
                    : Math.min(safeM, Math.max(4, countStraightMotorSlots(testS, ejector, req.includeSensor()) / 2));
            if (req.maxMotors() > 0) motors = Math.min(motors, req.maxMotors());
            motors = Math.max(1, motors);
            var layout = buildOctagon(testS, bestD, motors, req, cfg);
            int extraDelayTicks = computeExtraPost15kDelayTicks(layout, cfg, req.targetValue());
            var sim = AcceleratorSimulation.simulate(layout, cfg,
                    new AcceleratorSimulation.SimParams(req.targetValue(), simMode,
                            AcceleratorSimulation.SwitchOverride.AUTO_AT_TARGET, false, 20_000, 0,
                            delayTicks + extraDelayTicks, realisticRedstone));
            bestLayout = layout;
            bestSim = sim;
            finalS = testS;
            if (sim.isSuccess(req.targetValue())) break;
        }
        return new CandidateRecord(bestLayout, bestSim, finalS, bestD, bestLayout.count(AcceleratorParts.Kind.MOTOR));
    }

    private record CandidateRecord(AcceleratorLayout layout, AcceleratorSimulation.Result sim, int s, int d, int motors) {}

    /**
     * Constructs a verified chamfered octagon layout with straight arm length {@code s >= 3}
     * and diagonal chamfer steps {@code d >= 1}, co-locating {@code C1} / {@code C2} / {@code Sensor}
     * and optionally embedding the complete Plug-and-Play vanilla redstone circuit.
     */
    static AcceleratorLayout buildOctagon(int s, int d, int targetMotors, Request req, AcceleratorConfig cfg) {
        if (req.includeRedstone()) {
            return buildPlugAndPlayOctagon(Math.max(5, s), d, targetMotors, req, cfg);
        }
        return buildTrackOnlyOctagon(s, d, targetMotors, req);
    }

    /** Track-only chamfered octagon with co-located C1 / C2 / Sensor (preserves xLeft=0, zTop=1 geometry). */
    private static AcceleratorLayout buildTrackOnlyOctagon(int s, int d, int targetMotors, Request req) {
        boolean ejector = req.injectionPlan() == InjectionPlan.SWITCH_EJECTOR;
        boolean simultaneous = req.injectionPlan() == InjectionPlan.SIMULTANEOUS;
        int effectiveD = ejector ? Math.max(2, d) : Math.max(1, d);
        int ringSize = s + 2 * effectiveD;
        int w = ringSize;
        int l = ringSize + 1; // row z=0 holds outer Controller 1
        var layout = new AcceleratorLayout(w, l);

        int zTop = 1;
        int zBot = ringSize;
        int xLeft = 0;
        int xRight = ringSize - 1;
        int xArmStart = effectiveD;
        int xArmEnd = effectiveD + s - 1;
        int zArmStart = zTop + effectiveD;
        int zArmEnd = zTop + effectiveD + s - 1;

        placeStraightArms(layout, xLeft, xRight, zTop, zBot, xArmStart, xArmEnd, zArmStart, zArmEnd);

        // Controller 1 (z = 0 -> guaranteed ctrl1 in row-major order, OUTSIDE Top arm -> launches WEST / CCW)
        int ctrl1X = ejector ? (xArmStart + s / 2) : Math.min(xArmEnd - 1, xArmStart + Math.min(2, s / 2));
        layout.set(ctrl1X, zTop - 1, AcceleratorParts.Kind.CONTROLLER);

        // Co-located Controller 2 (or Switch Ring) + Speed Sensor
        int ctrl2EntryX = -1, ctrl2EntryZ = -1;
        int sensorX = -1, sensorZ = -1;

        if (ejector) {
            // Bottom-Right corner is SWITCH_RING + 1 exit ring EAST; Sensor sits on the SAME Bottom arm!
            layout.set(xArmEnd, zBot, AcceleratorParts.Kind.SWITCH_RING);
            layout.set(xArmEnd + 1, zBot, AcceleratorParts.Kind.RING);
            if (req.includeSensor() && s >= 3) {
                int trigLvl = AcceleratorConfig.guaranteedTriggerComparator(req.targetValue());
                sensorX = Math.max(xArmStart + 1, xArmEnd - Math.max(2, trigLvl - 1));
                sensorZ = zBot;
                layout.set(sensorX, sensorZ, AcceleratorParts.Kind.SENSOR);
            }
        } else if (simultaneous) {
            // Co-locate C2 INSIDE Top arm right opposite C1 -> launches EAST (CW, head-on!)
            ctrl2EntryX = s >= 4 ? Math.min(xArmEnd - 1, ctrl1X + 1) : ctrl1X;
            ctrl2EntryZ = zTop;
            layout.set(ctrl2EntryX, zTop + 1, AcceleratorParts.Kind.CONTROLLER);
            if (req.includeSensor() && s >= 3) {
                sensorX = xLeft;
                sensorZ = zArmStart + 1;
                layout.set(sensorX, sensorZ, AcceleratorParts.Kind.SENSOR);
            }
        } else {
            // AUTO_DELAYED: Co-locate Sensor (S) and C2 right beside each other on the West arm (near Top-Left C1!)
            if (s >= 4) {
                sensorX = xLeft;
                sensorZ = zArmStart + 1;
                if (req.includeSensor()) {
                    layout.set(sensorX, sensorZ, AcceleratorParts.Kind.SENSOR);
                }
                int trigLvl = AcceleratorConfig.guaranteedTriggerComparator(req.targetValue());
                // Place C2 INSIDE West arm near Sensor (S) -> launches NORTH (CW, head-on vs C1's CCW!)
                int zC2 = Math.min(zArmEnd - 1, Math.max(sensorZ + 1, sensorZ + Math.min(trigLvl - 1, s - 3)));
                ctrl2EntryX = xLeft;
                ctrl2EntryZ = zC2;
                layout.set(xLeft + 1, zC2, AcceleratorParts.Kind.CONTROLLER);
            } else {
                // s == 3: West arm has 1 interior cell (C2 entry ring), Sensor sits on Bottom arm
                ctrl2EntryX = xLeft;
                ctrl2EntryZ = zArmStart + 1;
                layout.set(xLeft + 1, ctrl2EntryZ, AcceleratorParts.Kind.CONTROLLER);
                if (req.includeSensor()) {
                    sensorX = xArmStart + 1;
                    sensorZ = zBot;
                    layout.set(sensorX, sensorZ, AcceleratorParts.Kind.SENSOR);
                }
            }
        }

        int placedMotors = placeDiagonalGuides(layout, effectiveD, xArmStart, xArmEnd, zTop, zBot, req.maxMotors());
        int boostX = ctrl1X - 1 > xArmStart ? ctrl1X - 1 : -1;
        placedMotors = placeStraightAndExtraMotors(layout, s, effectiveD, targetMotors, placedMotors,
                xLeft, xRight, zTop, zBot, xArmStart, xArmEnd, zArmStart, zArmEnd,
                ctrl1X, zTop, boostX, zTop, ctrl2EntryX, ctrl2EntryZ, sensorX, sensorZ);
        placeTachyonCollectors(layout, s, xLeft, xRight, zTop, zBot, xArmStart, xArmEnd, zArmStart, zArmEnd, req);
        return layout;
    }

    /**
     * Builds a chamfered octagon with an embedded, calibrated, 100% vanilla Plug-and-Play redstone circuit
     * (Droppers facing DOWN on controllers, Stone Button on C1, Comparator reading S, exact chordless N-dust
     * threshold filter >= 2 blocks clear of all rings, and parity-matched 1-Repeater trigger).
     */
    private static AcceleratorLayout buildPlugAndPlayOctagon(
            int s, int d, int targetMotors, Request req, AcceleratorConfig cfg
    ) {
        boolean ejector = req.injectionPlan() == InjectionPlan.SWITCH_EJECTOR;
        boolean simultaneous = req.injectionPlan() == InjectionPlan.SIMULTANEOUS;
        int effectiveD = ejector ? Math.max(2, d) : Math.max(1, d);
        int ringSize = s + 2 * effectiveD;
        int trigLvl = AcceleratorConfig.guaranteedTriggerComparator(req.targetValue());

        if (simultaneous) {
            return buildPlugAndPlaySimultaneous(s, effectiveD, ringSize, targetMotors, req);
        }
        if (ejector) {
            return buildPlugAndPlaySwitchEjector(s, effectiveD, ringSize, targetMotors, trigLvl, req);
        }
        return buildPlugAndPlayDelayedCollider(s, effectiveD, ringSize, targetMotors, trigLvl, req);
    }

    private static AcceleratorLayout buildPlugAndPlayDelayedCollider(
            int s, int effectiveD, int ringSize, int targetMotors, int trigLvl, Request req
    ) {
        int zTop = 0;
        int zBot = ringSize - 1;
        int zArmStart = zTop + effectiveD;
        int zArmEnd = zTop + effectiveD + s - 1;
        int zSensor = zArmStart + 1;
        // s >= 5 guarantees zArmEnd - 1 >= zSensor + 2 (zDelta >= 2)
        int maxZC2 = zArmEnd - 1;

        boolean post15k = req.targetValue() > AcceleratorConfig.minSpeedForComparator(15);
        int estMotors = Math.max(1, Math.min(targetMotors, countTotalMotorSlots(s, effectiveD, false, true)));
        int totalRsTicks = post15k ? estimatePost15kTotalRsTicks(s, effectiveD, estMotors, req.targetValue()) : 1;
        int maxChain = Math.max(0, (maxZC2 - (zSensor + 2)) - 1);
        int chainLen = post15k ? Math.min(maxChain, Math.max(1, (totalRsTicks + 3) / 4) - 1) : 0;
        int[] repDelays = distributeRepeaterDelays(totalRsTicks, chainLen + 1);

        int zFilter;
        int zC2;
        if (chainLen >= 1) {
            zFilter = Math.min(maxZC2 - chainLen - 1, Math.max(zSensor + 2, zSensor + trigLvl - 2));
            zC2 = zFilter + chainLen + 1;
        } else {
            zC2 = trigLvl <= 2
                    ? Math.min(maxZC2, zSensor + 2)
                    : Math.min(maxZC2, Math.max(zSensor + 2, zSensor + trigLvl - 2));
            zFilter = zC2;
        }
        int zDelta = zFilter - zSensor; // guaranteed >= 2

        // Compute exact West margin width needed for chordless N-dust filter (or N<=2 path)
        int shift;
        int kWest;
        if (trigLvl <= 2) {
            shift = 1;
            kWest = 1; // x=0..3 margin (xLeft=4)
        } else {
            int rem = trigLvl - (zDelta + 2);
            if (rem < 0) {
                // Shouldn't happen because zFilter <= zSensor + trigLvl - 2, unless trigLvl == 3 & zDelta == 2 (rem = -1)
                zFilter = zSensor + 1;
                zC2 = chainLen >= 1 ? zFilter + chainLen + 1 : zFilter;
                zDelta = 1;
                rem = trigLvl - (zDelta + 2); // 0
            }
            shift = (rem % 2 == 0) ? 1 : 2;
            kWest = Math.max(0, (trigLvl - (zDelta + 1 + shift)) / 2);
        }
        int xEnd = kWest;
        int xStart = kWest + shift;
        int xLeft = Math.max(3, xStart + 2); // >= 2 blocks clear of West arm (xLeft)
        int xRight = xLeft + ringSize - 1;
        int xArmStart = xLeft + effectiveD;
        int xArmEnd = xLeft + effectiveD + s - 1;

        int w = xLeft + ringSize;
        int l = ringSize;
        var layout = new AcceleratorLayout(w, l);

        placeStraightArms(layout, xLeft, xRight, zTop, zBot, xArmStart, xArmEnd, zArmStart, zArmEnd);

        // C1: INSIDE Top arm at z = zTop + 1 (smallest z -> ctrl1!), launches EAST (CW)
        int ctrl1X = xArmStart + 1;
        layout.set(ctrl1X, zTop + 1, AcceleratorParts.Kind.CONTROLLER);

        // Sensor (S) on West arm + C2 OUTSIDE West arm at (xLeft - 1, zC2) -> launches SOUTH (CCW, head-on!)
        layout.set(xLeft, zSensor, AcceleratorParts.Kind.SENSOR);
        layout.set(xLeft - 1, zC2, AcceleratorParts.Kind.CONTROLLER);

        int placedMotors = placeDiagonalGuides(layout, effectiveD, xArmStart, xArmEnd, zTop, zBot, req.maxMotors());
        int boostX = ctrl1X + 1 < xArmEnd ? ctrl1X + 1 : -1;
        placedMotors = placeStraightAndExtraMotors(layout, s, effectiveD, targetMotors, placedMotors,
                xLeft, xRight, zTop, zBot, xArmStart, xArmEnd, zArmStart, zArmEnd,
                ctrl1X, zTop, boostX, zTop, xLeft, zC2, xLeft, zSensor);
        placeTachyonCollectors(layout, s, xLeft, xRight, zTop, zBot, xArmStart, xArmEnd, zArmStart, zArmEnd, req);

        // Build complete Plug-and-Play vanilla redstone circuit
        var extras = new ArrayList<ReactorLayout.Placement>();

        // 1. C1 Top Dropper (facing=down) + Stone Button (face=floor)
        extras.add(new ReactorLayout.Placement(ctrl1X, 1, zTop + 1, "minecraft:dropper", Map.of("facing", "down")));
        extras.add(new ReactorLayout.Placement(ctrl1X, 2, zTop + 1, "minecraft:stone_button",
                Map.of("face", "floor", "facing", "south")));

        // 2. C2 Top Dropper (facing=down)
        extras.add(new ReactorLayout.Placement(xLeft - 1, 1, zC2, "minecraft:dropper", Map.of("facing", "down")));

        // 3. Comparator reading East from Sensor (S) at (xLeft, 0, zSensor), outputting West into (xLeft - 2, 0, zSensor)
        extras.add(new ReactorLayout.Placement(xLeft - 1, 0, zSensor, "minecraft:comparator",
                Map.of("facing", "east", "mode", "compare")));

        // 4. Exact calibrated vanilla redstone threshold path
        if (trigLvl == 1) {
            // Dust #1 at (xLeft - 2, 0, zSensor) -> Repeater South -> smooth_stone (xLeft - 2, 0, zC2) -> dust on top -> C2 Dropper
            extras.add(new ReactorLayout.Placement(xLeft - 2, 0, zSensor, "minecraft:redstone_wire"));
            extras.add(new ReactorLayout.Placement(xLeft - 2, 0, zSensor + 1, "minecraft:repeater",
                    Map.of("facing", "north", "delay", "1")));
            extras.add(new ReactorLayout.Placement(xLeft - 2, 0, zC2, "minecraft:smooth_stone"));
            extras.add(new ReactorLayout.Placement(xLeft - 2, 1, zC2, "minecraft:redstone_wire"));
        } else if (trigLvl == 2) {
            // Dust #1 at (xLeft - 2, 0, zSensor) -> Dust #2 at (xLeft - 3, 0, zSensor) -> Repeater South -> smooth_stone -> Repeater East -> C2 Dropper
            extras.add(new ReactorLayout.Placement(xLeft - 2, 0, zSensor, "minecraft:redstone_wire"));
            extras.add(new ReactorLayout.Placement(xLeft - 3, 0, zSensor, "minecraft:redstone_wire"));
            extras.add(new ReactorLayout.Placement(xLeft - 3, 0, zSensor + 1, "minecraft:repeater",
                    Map.of("facing", "north", "delay", "1")));
            extras.add(new ReactorLayout.Placement(xLeft - 3, 0, zC2, "minecraft:smooth_stone"));
            extras.add(new ReactorLayout.Placement(xLeft - 3, 1, zC2, "minecraft:redstone_wire"));
            extras.add(new ReactorLayout.Placement(xLeft - 2, 0, zC2, "minecraft:smooth_stone"));
            extras.add(new ReactorLayout.Placement(xLeft - 2, 1, zC2, "minecraft:repeater",
                    Map.of("facing", "west", "delay", "1")));
        } else {
            // Exact N-block chordless '[' path from (xStart, 0, zSensor) to (xEnd, zFilter)
            // Leg A: West along z = zSensor from xStart down to xWest = 0
            for (int x = xStart; x >= 0; x--) {
                extras.add(new ReactorLayout.Placement(x, 0, zSensor, "minecraft:redstone_wire"));
            }
            // Leg B: South along x = 0 from zSensor + 1 to zFilter
            for (int z = zSensor + 1; z <= zFilter; z++) {
                boolean climbLast = (chainLen == 0 && z == zFilter && xEnd == 0);
                if (climbLast) {
                    extras.add(new ReactorLayout.Placement(0, 0, zFilter, "minecraft:smooth_stone"));
                    extras.add(new ReactorLayout.Placement(0, 1, zFilter, "minecraft:redstone_wire"));
                } else {
                    extras.add(new ReactorLayout.Placement(0, 0, z, "minecraft:redstone_wire"));
                }
            }
            // Leg C: East along z = zFilter from x = 1 to xEnd
            for (int x = 1; x <= xEnd; x++) {
                boolean climbLast = (chainLen == 0 && x == xEnd);
                if (climbLast) {
                    extras.add(new ReactorLayout.Placement(x, 0, zFilter, "minecraft:smooth_stone"));
                    extras.add(new ReactorLayout.Placement(x, 1, zFilter, "minecraft:redstone_wire"));
                } else {
                    extras.add(new ReactorLayout.Placement(x, 0, zFilter, "minecraft:redstone_wire"));
                }
            }
            // Optional post-Lv.15 delay repeater bank along x = xEnd (>= 3 blocks clear of xLeft!)
            if (chainLen >= 1) {
                for (int i = 0; i < chainLen; i++) {
                    extras.add(new ReactorLayout.Placement(xEnd, 0, zFilter + 1 + i, "minecraft:repeater",
                            Map.of("facing", "north", "delay", Integer.toString(repDelays[i]))));
                }
                extras.add(new ReactorLayout.Placement(xEnd, 0, zC2, "minecraft:smooth_stone"));
                extras.add(new ReactorLayout.Placement(xEnd, 1, zC2, "minecraft:redstone_wire"));
            }
            // Parity-matched termination Repeater directly powering C2's Dropper at (xLeft - 1, 1, zC2)
            int termDelay = repDelays[chainLen];
            if (shift == 1) {
                // Repeater at (xLeft - 2, 1, zC2) points EAST directly into C2 Dropper (xLeft - 1, 1, zC2)
                extras.add(new ReactorLayout.Placement(xLeft - 2, 0, zC2, "minecraft:smooth_stone"));
                extras.add(new ReactorLayout.Placement(xLeft - 2, 1, zC2, "minecraft:repeater",
                        Map.of("facing", "west", "delay", Integer.toString(termDelay))));
            } else {
                // Repeater at (xLeft - 3, 1, zC2) strongly powers smooth_stone at (xLeft - 2, 1, zC2) -> C2 Dropper!
                extras.add(new ReactorLayout.Placement(xLeft - 3, 0, zC2, "minecraft:smooth_stone"));
                extras.add(new ReactorLayout.Placement(xLeft - 3, 1, zC2, "minecraft:repeater",
                        Map.of("facing", "west", "delay", Integer.toString(termDelay))));
                extras.add(new ReactorLayout.Placement(xLeft - 2, 0, zC2, "minecraft:smooth_stone"));
                extras.add(new ReactorLayout.Placement(xLeft - 2, 1, zC2, "minecraft:smooth_stone"));
            }
        }

        layout.setExtraPlacements(extras);
        return layout;
    }

    private static AcceleratorLayout buildPlugAndPlaySwitchEjector(
            int s, int effectiveD, int ringSize, int targetMotors, int trigLvl, Request req
    ) {
        int zTop = 1;
        int zBot = ringSize;
        int xLeft = 0;
        int xRight = ringSize - 1;
        int xArmStart = effectiveD;
        int xArmEnd = effectiveD + s - 1;
        int zArmStart = zTop + effectiveD;
        int zArmEnd = zTop + effectiveD + s - 1;

        int xSw = xArmEnd;
        boolean post15k = req.targetValue() > AcceleratorConfig.minSpeedForComparator(15);
        int estMotors = Math.max(1, Math.min(targetMotors, countTotalMotorSlots(s, effectiveD, true, true)));
        int totalRsTicks = post15k ? estimatePost15kTotalRsTicks(s, effectiveD, estMotors, req.targetValue()) : 1;
        int maxChain = Math.min(12, Math.max(0, s - 3));
        int chainLen = post15k ? Math.min(maxChain, Math.max(1, (totalRsTicks + 3) / 4) - 1) : 0;
        int[] repDelays = distributeRepeaterDelays(totalRsTicks, chainLen + 1);

        int xSensor;
        int xDelta;
        int shift;
        int kSouth;
        if (trigLvl <= 2) {
            xSensor = Math.max(xArmStart + 1, xSw - 2);
            xDelta = xSw - xSensor;
            shift = 1;
            kSouth = 1;
        } else if (chainLen >= 1) {
            xSensor = Math.max(xArmStart + 1, xSw - Math.max(2, 14 - chainLen));
            xDelta = xSw - xSensor;
            int rem = trigLvl - (xDelta + chainLen);
            if (rem < 1) {
                chainLen = Math.max(0, trigLvl - xDelta - 1);
                repDelays = distributeRepeaterDelays(totalRsTicks, chainLen + 1);
                rem = trigLvl - (xDelta + chainLen);
            }
            shift = (rem % 2 == 1) ? 1 : 2;
            kSouth = Math.max(0, (trigLvl - (xDelta + chainLen + shift)) / 2);
        } else {
            xSensor = Math.max(xArmStart + 1, xSw - Math.max(2, trigLvl - 1));
            xDelta = xSw - xSensor;
            int rem = trigLvl - (xDelta + 1);
            if (rem <= 0) {
                // Direct straight East line of exact N dust along z = zBot + 2
                xSensor = xSw - (trigLvl - 1);
                xDelta = trigLvl - 1;
                shift = 1;
                kSouth = 0;
            } else {
                shift = (rem % 2 == 0) ? 1 : 2;
                kSouth = Math.max(0, (trigLvl - (xDelta + shift)) / 2);
            }
        }
        int zEnd = zBot + 1 + shift + chainLen;
        int zSouth = zEnd + kSouth;
        int w = ringSize;
        int l = Math.max(ringSize + 1, zSouth + 1);
        var layout = new AcceleratorLayout(w, l);

        placeStraightArms(layout, xLeft, xRight, zTop, zBot, xArmStart, xArmEnd, zArmStart, zArmEnd);

        // C1 OUTSIDE Top arm -> CCW
        int ctrl1X = xArmStart + s / 2;
        layout.set(ctrl1X, zTop - 1, AcceleratorParts.Kind.CONTROLLER);

        // Bottom-Right SWITCH_RING + 1 straight exit ring EAST; Sensor on Bottom arm
        layout.set(xSw, zBot, AcceleratorParts.Kind.SWITCH_RING);
        layout.set(xSw + 1, zBot, AcceleratorParts.Kind.RING);
        layout.set(xSensor, zBot, AcceleratorParts.Kind.SENSOR);

        int placedMotors = placeDiagonalGuides(layout, effectiveD, xArmStart, xArmEnd, zTop, zBot, req.maxMotors());
        int boostX = ctrl1X - 1 > xArmStart ? ctrl1X - 1 : -1;
        placedMotors = placeStraightAndExtraMotors(layout, s, effectiveD, targetMotors, placedMotors,
                xLeft, xRight, zTop, zBot, xArmStart, xArmEnd, zArmStart, zArmEnd,
                ctrl1X, zTop, boostX, zTop, -1, -1, xSensor, zBot);
        placeTachyonCollectors(layout, s, xLeft, xRight, zTop, zBot, xArmStart, xArmEnd, zArmStart, zArmEnd, req);

        var extras = new ArrayList<ReactorLayout.Placement>();
        // C1 Top Dropper + Stone Button
        extras.add(new ReactorLayout.Placement(ctrl1X, 1, zTop - 1, "minecraft:dropper", Map.of("facing", "down")));
        extras.add(new ReactorLayout.Placement(ctrl1X, 2, zTop - 1, "minecraft:stone_button",
                Map.of("face", "floor", "facing", "north")));

        // Comparator reading North from Sensor (S), outputting South to (xSensor, 0, zBot + 2)
        extras.add(new ReactorLayout.Placement(xSensor, 0, zBot + 1, "minecraft:comparator",
                Map.of("facing", "north", "mode", "compare")));

        int termDelay = repDelays[chainLen];
        if (trigLvl <= 2) {
            extras.add(new ReactorLayout.Placement(xSensor, 0, zBot + 2, "minecraft:redstone_wire"));
            int repZ = zBot + 3;
            if (trigLvl == 2) {
                extras.add(new ReactorLayout.Placement(xSensor, 0, zBot + 3, "minecraft:redstone_wire"));
                repZ = zBot + 4;
                if (l <= repZ) {
                    layout.resize(w, repZ + 1);
                }
            }
            extras.add(new ReactorLayout.Placement(xSensor + 1, 0, repZ - 1, "minecraft:repeater",
                    Map.of("facing", "west", "delay", "1")));
            for (int x = xSensor + 2; x <= xSw; x++) {
                extras.add(new ReactorLayout.Placement(x, 0, repZ - 1, "minecraft:redstone_wire"));
            }
            for (int z = repZ - 2; z >= zBot + 2; z--) {
                extras.add(new ReactorLayout.Placement(xSw, 0, z, "minecraft:redstone_wire"));
            }
            extras.add(new ReactorLayout.Placement(xSw, 0, zBot + 1, "minecraft:repeater",
                    Map.of("facing", "south", "delay", Integer.toString(termDelay))));
        } else {
            // Exact N-block chordless '[' path along South channel z >= zBot + 2
            // Leg A: South from zBot + 2 down to zSouth
            for (int z = zBot + 2; z <= zSouth; z++) {
                extras.add(new ReactorLayout.Placement(xSensor, 0, z, "minecraft:redstone_wire"));
            }
            // Leg B: East along z = zSouth from xSensor + 1 to xSw
            for (int x = xSensor + 1; x <= xSw; x++) {
                extras.add(new ReactorLayout.Placement(x, 0, zSouth, "minecraft:redstone_wire"));
            }
            // Leg C: North along x = xSw from zSouth - 1 up to zEnd
            for (int z = zSouth - 1; z >= zEnd; z--) {
                extras.add(new ReactorLayout.Placement(xSw, 0, z, "minecraft:redstone_wire"));
            }
            // Optional post-Lv.15 delay repeaters heading North along x = xSw from zEnd - 1 up to zBot + 1 + shift
            for (int i = 0; i < chainLen; i++) {
                extras.add(new ReactorLayout.Placement(xSw, 0, zEnd - 1 - i, "minecraft:repeater",
                        Map.of("facing", "south", "delay", Integer.toString(repDelays[i]))));
            }
            if (shift == 1) {
                // Repeater at (xSw, 0, zBot + 1) points NORTH directly into SWITCH_RING at (xSw, 0, zBot)
                extras.add(new ReactorLayout.Placement(xSw, 0, zBot + 1, "minecraft:repeater",
                        Map.of("facing", "south", "delay", Integer.toString(termDelay))));
            } else {
                // Repeater at (xSw, 0, zBot + 2) strongly powers smooth_stone at (xSw, 0, zBot + 1) -> SWITCH_RING!
                extras.add(new ReactorLayout.Placement(xSw, 0, zBot + 1, "minecraft:smooth_stone"));
                extras.add(new ReactorLayout.Placement(xSw, 0, zBot + 2, "minecraft:repeater",
                        Map.of("facing", "south", "delay", Integer.toString(termDelay))));
            }
        }

        layout.setExtraPlacements(extras);
        return layout;
    }

    private static AcceleratorLayout buildPlugAndPlaySimultaneous(
            int s, int effectiveD, int ringSize, int targetMotors, Request req
    ) {
        int zTop = 1;
        int zBot = ringSize;
        int xLeft = 0;
        int xRight = ringSize - 1;
        int xArmStart = effectiveD;
        int xArmEnd = effectiveD + s - 1;
        int zArmStart = zTop + effectiveD;
        int zArmEnd = zTop + effectiveD + s - 1;

        var layout = new AcceleratorLayout(ringSize, ringSize + 1);
        placeStraightArms(layout, xLeft, xRight, zTop, zBot, xArmStart, xArmEnd, zArmStart, zArmEnd);

        int ctrlX = xArmStart + s / 2;
        layout.set(ctrlX, zTop - 1, AcceleratorParts.Kind.CONTROLLER); // C1 outside (CCW)
        layout.set(ctrlX, zTop + 1, AcceleratorParts.Kind.CONTROLLER); // C2 inside (CW)
        int sensorX = -1, sensorZ = -1;
        if (req.includeSensor()) {
            sensorX = xLeft;
            sensorZ = zArmStart + 1;
            layout.set(sensorX, sensorZ, AcceleratorParts.Kind.SENSOR);
        }

        int placedMotors = placeDiagonalGuides(layout, effectiveD, xArmStart, xArmEnd, zTop, zBot, req.maxMotors());
        int boostX = ctrlX - 1 > xArmStart ? ctrlX - 1 : -1;
        placeStraightAndExtraMotors(layout, s, effectiveD, targetMotors, placedMotors,
                xLeft, xRight, zTop, zBot, xArmStart, xArmEnd, zArmStart, zArmEnd,
                ctrlX, zTop, boostX, zTop, ctrlX, zTop, sensorX, sensorZ);
        placeTachyonCollectors(layout, s, xLeft, xRight, zTop, zBot, xArmStart, xArmEnd, zArmStart, zArmEnd, req);

        // Symmetric 0-skew dual dropper trigger bridge at y=2 (1 full air block clear above the y=0 ring!)
        var extras = new ArrayList<ReactorLayout.Placement>();
        extras.add(new ReactorLayout.Placement(ctrlX, 1, zTop - 1, "minecraft:dropper", Map.of("facing", "down")));
        extras.add(new ReactorLayout.Placement(ctrlX, 1, zTop + 1, "minecraft:dropper", Map.of("facing", "down")));
        extras.add(new ReactorLayout.Placement(ctrlX, 2, zTop, "minecraft:smooth_stone"));
        extras.add(new ReactorLayout.Placement(ctrlX, 2, zTop - 1, "minecraft:redstone_wire"));
        extras.add(new ReactorLayout.Placement(ctrlX, 2, zTop + 1, "minecraft:redstone_wire"));
        extras.add(new ReactorLayout.Placement(ctrlX, 3, zTop, "minecraft:stone_button",
                Map.of("face", "floor", "facing", "north")));
        layout.setExtraPlacements(extras);
        return layout;
    }

    private static void placeStraightArms(AcceleratorLayout layout, int xLeft, int xRight, int zTop, int zBot,
                                          int xArmStart, int xArmEnd, int zArmStart, int zArmEnd) {
        for (int x = xArmStart; x <= xArmEnd; x++) {
            layout.set(x, zTop, AcceleratorParts.Kind.RING);
            layout.set(x, zBot, AcceleratorParts.Kind.RING);
        }
        for (int z = zArmStart; z <= zArmEnd; z++) {
            layout.set(xLeft, z, AcceleratorParts.Kind.RING);
            layout.set(xRight, z, AcceleratorParts.Kind.RING);
        }
    }

    private static int placeDiagonalGuides(AcceleratorLayout layout, int effectiveD,
                                           int xArmStart, int xArmEnd, int zTop, int zBot, int maxMotors) {
        int placedMotors = 0;
        if (effectiveD >= 3) {
            for (int k = 2; k < effectiveD; k += 2) {
                int[][] pts = {
                        { xArmStart - k, zTop + k },      // Top-Left
                        { xArmEnd + k, zTop + k },        // Top-Right
                        { xArmStart - k, zBot - k },      // Bottom-Left
                        { xArmEnd + k, zBot - k }         // Bottom-Right
                };
                for (int[] pt : pts) {
                    boolean useMotor = maxMotors == 0 || placedMotors < maxMotors;
                    layout.set(pt[0], pt[1], useMotor ? AcceleratorParts.Kind.MOTOR : AcceleratorParts.Kind.SENSOR);
                    if (useMotor) placedMotors++;
                }
            }
        }
        return placedMotors;
    }

    private static int placeStraightAndExtraMotors(
            AcceleratorLayout layout, int s, int effectiveD, int targetMotors, int placedMotors,
            int xLeft, int xRight, int zTop, int zBot,
            int xArmStart, int xArmEnd, int zArmStart, int zArmEnd,
            int ctrl1EntryX, int ctrl1EntryZ, int boostX, int boostZ,
            int ctrl2EntryX, int ctrl2EntryZ, int sensorX, int sensorZ
    ) {
        var slots = new ArrayList<int[]>();
        if (boostX >= 0 && !(boostX == ctrl1EntryX && boostZ == ctrl1EntryZ)
                && !(boostX == ctrl2EntryX && boostZ == ctrl2EntryZ)
                && !(boostX == sensorX && boostZ == sensorZ)) {
            slots.add(new int[]{ boostX, boostZ });
        }
        for (int i = 1; i < s - 1; i++) {
            int tx = xArmStart + i;
            if (!(tx == ctrl1EntryX && zTop == ctrl1EntryZ)
                    && !(tx == boostX && zTop == boostZ)
                    && !(tx == ctrl2EntryX && zTop == ctrl2EntryZ)
                    && !(tx == sensorX && zTop == sensorZ)) {
                slots.add(new int[]{ tx, zTop });
            }
            int bx = xArmStart + i;
            if (!(bx == ctrl1EntryX && zBot == ctrl1EntryZ)
                    && !(bx == ctrl2EntryX && zBot == ctrl2EntryZ)
                    && !(bx == sensorX && zBot == sensorZ)) {
                slots.add(new int[]{ bx, zBot });
            }
            int lz = zArmStart + i;
            if (!(xLeft == ctrl1EntryX && lz == ctrl1EntryZ)
                    && !(xLeft == ctrl2EntryX && lz == ctrl2EntryZ)
                    && !(xLeft == sensorX && lz == sensorZ)) {
                slots.add(new int[]{ xLeft, lz });
            }
            int rz = zArmStart + i;
            if (!(xRight == ctrl1EntryX && rz == ctrl1EntryZ)
                    && !(xRight == ctrl2EntryX && rz == ctrl2EntryZ)
                    && !(xRight == sensorX && rz == sensorZ)) {
                slots.add(new int[]{ xRight, rz });
            }
        }

        int needed = Math.max(0, targetMotors - placedMotors);
        if (placedMotors == 0 && needed == 0 && !slots.isEmpty()) needed = 1;
        if (!slots.isEmpty() && needed > 0) {
            int toPlace = Math.min(needed, slots.size());
            layout.set(slots.get(0)[0], slots.get(0)[1], AcceleratorParts.Kind.MOTOR);
            placedMotors++;
            int rest = toPlace - 1;
            int restSlots = slots.size() - 1;
            for (int i = 0; i < rest && restSlots > 0; i++) {
                int idx = 1 + (int) ((long) i * restSlots / rest);
                int[] pos = slots.get(idx);
                if (layout.get(pos[0], pos[1]) != AcceleratorParts.Kind.MOTOR) {
                    layout.set(pos[0], pos[1], AcceleratorParts.Kind.MOTOR);
                    placedMotors++;
                }
            }
        }

        int extraNeeded = Math.max(0, targetMotors - placedMotors);
        if (extraNeeded > 0 && effectiveD >= 2) {
            var extraDiag = new ArrayList<int[]>();
            for (int k = 1; k < effectiveD; k += 2) {
                extraDiag.add(new int[]{ xArmStart - k, zTop + k });
                extraDiag.add(new int[]{ xArmEnd + k, zTop + k });
                extraDiag.add(new int[]{ xArmStart - k, zBot - k });
                extraDiag.add(new int[]{ xArmEnd + k, zBot - k });
            }
            int toPlace = Math.min(extraNeeded, extraDiag.size());
            for (int i = 0; i < toPlace; i++) {
                int idx = (int) ((long) i * extraDiag.size() / toPlace);
                int[] pt = extraDiag.get(idx);
                if (layout.get(pt[0], pt[1]) == AcceleratorParts.Kind.EMPTY) {
                    layout.set(pt[0], pt[1], AcceleratorParts.Kind.MOTOR);
                    placedMotors++;
                }
            }
        }
        return placedMotors;
    }

    private static void placeTachyonCollectors(
            AcceleratorLayout layout, int s, int xLeft, int xRight, int zTop, int zBot,
            int xArmStart, int xArmEnd, int zArmStart, int zArmEnd, Request req
    ) {
        if (!req.includeTachyonCollectors() || s < 3) return;
        int maxRange = Math.max(2, AcceleratorConfig.tachyonMaxRange(req.targetValue()));
        int offset = Math.min(2, Math.max(1, maxRange - 1));
        int[][] candidates = {
                { xArmStart + 1, zBot - offset },
                { xArmEnd - 1, zBot - offset },
                { xLeft + offset, zArmStart + 1 },
                { xRight - offset, zArmEnd - 1 }
        };
        for (int[] c : candidates) {
            if (c[0] > xLeft && c[0] < xRight && c[1] > zTop && c[1] < zBot
                    && layout.get(c[0], c[1]) == AcceleratorParts.Kind.EMPTY) {
                layout.set(c[0], c[1], AcceleratorParts.Kind.TACHYON_COLLECTOR);
            }
        }
    }
}
