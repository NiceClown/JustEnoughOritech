package com.justenoughoritech.accel;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Constraint-driven Particle Accelerator Auto-Designer.
 * Generates chamfered octagonal collider rings or switch-ring exit beams, solves exact bend-safety
 * and Lap-1 gate-spacing invariants (including diagonal guide motors for {@code D >= 3}), and verifies
 * every winning candidate through {@link AcceleratorSimulation#simulate}.
 */
public final class AcceleratorDesigner {
    public enum GoalMode {
        COLLISION_RECIPE,
        BLACK_HOLE,
        END_PORTAL,
        NETHER_PORTAL,
        CUSTOM_SPEED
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
            boolean includeTachyonCollectors
    ) {
        public Request {
            goalMode = goalMode == null ? GoalMode.COLLISION_RECIPE : goalMode;
            targetValue = Math.clamp(targetValue, 1, 50_000);
            injectionPlan = injectionPlan == null ? defaultPlan(goalMode) : injectionPlan;
            maxRampTicks = Math.max(0, maxRampTicks);
            maxLaps = Math.max(0, maxLaps);
            maxMotors = Math.max(0, maxMotors);
            maxFootprint = Math.clamp(maxFootprint <= 0 ? 64 : maxFootprint, 7, AcceleratorLayout.MAX_DIM);
            priority = priority == null ? Priority.BALANCED : priority;
        }

        public static InjectionPlan defaultPlan(GoalMode mode) {
            return switch (mode) {
                case BLACK_HOLE, END_PORTAL, NETHER_PORTAL -> InjectionPlan.SWITCH_EJECTOR;
                case COLLISION_RECIPE, CUSTOM_SPEED -> InjectionPlan.AUTO_DELAYED;
            };
        }

        public static Request compactCollider(int targetEnergy) {
            return new Request(GoalMode.COLLISION_RECIPE, targetEnergy, InjectionPlan.AUTO_DELAYED,
                    0, 0, 0, 64, Priority.COMPACT, true, false);
        }

        public static Request switchEjector(GoalMode mode, int targetSpeed, boolean collectors) {
            return new Request(mode, targetSpeed, InjectionPlan.SWITCH_EJECTOR,
                    0, 0, 0, 96, Priority.BALANCED, true, collectors);
        }
    }

    public record Result(
            AcceleratorLayout layout,
            AcceleratorSimulation.Result simulation,
            boolean exactConstraintsMet,
            String statusKey,
            int straightArm,
            int diagonalSteps,
            int motorCount
    ) {}

    private AcceleratorDesigner() {}

    public static Result design(Request request, AcceleratorConfig config) {
        return design(request, config, null);
    }

    public static Result design(Request request, AcceleratorConfig config, AtomicBoolean cancelled) {
        AcceleratorConfig cfg = config == null ? AcceleratorConfig.DEFAULT : config;
        Request req = request == null ? Request.compactCollider(500) : request;

        int target = req.targetValue();
        boolean ejector = req.injectionPlan() == InjectionPlan.SWITCH_EJECTOR;
        boolean simultaneous = req.injectionPlan() == InjectionPlan.SIMULTANEOUS;

        // Effective peak velocity a single particle must safely bend through
        long peakBeamVelocity = simultaneous ? Math.max(2L, (target + 1L) / 2L) : target;
        double reqBend = cfg.requiredBendDistanceFor((float) peakBeamVelocity) * 1.05; // 5% safety margin

        AcceleratorSimulation.InjectionMode simMode = switch (req.injectionPlan()) {
            case AUTO_DELAYED -> AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER;
            case SIMULTANEOUS -> AcceleratorSimulation.InjectionMode.SIMULTANEOUS_COLLIDER;
            case SWITCH_EJECTOR -> AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH;
        };

        int extraWidth = 0; // Switch exit ring sits cleanly inside chamfer corner at (xArmEnd + 1, zBot) for d >= 2
        int extraLength = 1; // +1 row at top for outer controller 1
        int maxRingDim = Math.min(req.maxFootprint() - Math.max(extraWidth, extraLength), AcceleratorLayout.MAX_DIM - 3);
        if (maxRingDim < 5) maxRingDim = 5;

        // Enumerate feasible chamfered octagons (S, D)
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
            if (maxS < 3) break;

            // Compute minimum S that satisfies bend physics for this D
            int minS = Math.max(3, minStraightForBend(d, diagLen, reqBend, cfg));
            if (minS > maxS) continue;

            // Sample S values: minimum bend-safe S plus progressively larger S if needed for motor count / lap / time constraints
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
                int outerW = ringSize + extraWidth;
                int outerL = ringSize + extraLength;
                if (outerW > req.maxFootprint() || outerL > req.maxFootprint()) continue;

                // Determine available motor slots along the 4 straight arms + mandatory diagonal guides (when D >= 3)
                int mandatoryDiagGuides = d >= 3 ? 4 * ((d - 1) / 2) : 0;
                int straightMotorSlots = countStraightMotorSlots(s, ejector, req.includeSensor());
                int maxAvailMotors = straightMotorSlots + mandatoryDiagGuides;
                int motorCap = req.maxMotors() > 0 ? Math.min(req.maxMotors(), maxAvailMotors) : maxAvailMotors;
                if (motorCap < 1) motorCap = 1;

                // Compute desired motor counts to test for this (S, D)
                var motorCounts = chooseMotorSamples(target, peakBeamVelocity, ringSize, d,
                        mandatoryDiagGuides, motorCap, req);

                for (int motors : motorCounts) {
                    if (cancelled != null && cancelled.get()) break;
                    if (++evaluated > 220 && bestExact != null) break;

                    AcceleratorLayout layout = buildOctagon(s, d, motors, req, cfg);
                    int simTickCap = req.maxRampTicks() > 0 ? Math.max(req.maxRampTicks() + 100, 1200) : 8_000;
                    var simParams = new AcceleratorSimulation.SimParams(
                            target, simMode, AcceleratorSimulation.SwitchOverride.AUTO_AT_TARGET,
                            false, Math.min(20_000, simTickCap), 0);
                    AcceleratorSimulation.Result sim = AcceleratorSimulation.simulate(layout, cfg, simParams);

                    boolean achieved = sim.isSuccess(target);
                    boolean timeOk = req.maxRampTicks() == 0 || sim.ticksElapsed() <= req.maxRampTicks();
                    boolean lapsOk = req.maxLaps() == 0 || sim.lapsCompleted() <= req.maxLaps();
                    boolean motorsOk = req.maxMotors() == 0 || layout.count(AcceleratorParts.Kind.MOTOR) <= req.maxMotors();
                    boolean bufferOk = !sim.motorBufferExceeded();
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
            // Even footprint cap was smaller than minimum bend-safe ring -> build smallest physically safe ring regardless of maxFootprint
            var fallback = buildPhysicsMinimumFallback(req, cfg, peakBeamVelocity, reqBend, simMode, ejector);
            return new Result(fallback.layout(), fallback.sim(), false,
                    "gui.just_enough_oritech.accel.design_footprint_tight",
                    fallback.s(), fallback.d(), fallback.motors());
        }

        String statusKey;
        if (winner.exact()) {
            statusKey = "gui.just_enough_oritech.accel.design_ok";
        } else if (!winner.sim().isSuccess(target)) {
            statusKey = "gui.just_enough_oritech.accel.design_unmet";
        } else if (winner.sim().motorBufferExceeded()) {
            statusKey = "gui.just_enough_oritech.accel.design_buffer_warn";
        } else {
            statusKey = "gui.just_enough_oritech.accel.design_partial";
        }

        return new Result(winner.layout(), winner.sim(), winner.exact(), statusKey,
                winner.s(), winner.d(), winner.motors());
    }

    private static int minStraightForBend(int d, double diagLen, double reqBend, AcceleratorConfig cfg) {
        if (cfg.bendTripleMin()) {
            // 3*min(S, diagLen) + max(S, diagLen) > reqBend
            // Case 1: S <= diagLen => 3*S + diagLen > reqBend => S > (reqBend - diagLen) / 3
            // Case 2: S > diagLen => 3*diagLen + S > reqBend => S > reqBend - 3*diagLen
            if (4.0 * diagLen >= reqBend) {
                return Math.max(3, (int) Math.ceil((reqBend - diagLen) / 3.0));
            }
            return Math.max(3, (int) Math.ceil(reqBend - 3.0 * diagLen));
        } else {
            // S + diagLen > reqBend
            return Math.max(3, (int) Math.ceil(reqBend - diagLen));
        }
    }

    private static int countStraightMotorSlots(int s, boolean ejector, boolean includeSensor) {
        // Each straight arm has s cells; 2 ends are corner rings -> (s - 2) interior cells per arm.
        int perArm = Math.max(0, s - 2);
        // Reserve 1 cell on top straight for Controller 1 entry ring; 1 on bottom for Controller 2 entry ring (if collider);
        // 1 on left/right/bottom for Sensor (if includeSensor).
        int reserved = ejector ? (includeSensor ? 2 : 1) : (includeSensor ? 3 : 2);
        return Math.max(1, 4 * perArm - reserved);
    }

    private static List<Integer> chooseMotorSamples(int target, long peakBeamVelocity, int ringSize, int d,
                                                    int diagGuides, int motorCap, Request req) {
        var set = new java.util.TreeSet<Integer>();
        int minM = Math.max(1, Math.min(motorCap, diagGuides > 0 ? diagGuides : 1));
        set.add(minM);
        set.add(motorCap);

        // If user set maxLaps, compute exact motors needed: ceil((peakBeamVelocity - 1) / maxLaps)
        if (req.maxLaps() > 0) {
            int needed = (int) Math.ceil(Math.max(1.0, peakBeamVelocity - 1.0) / req.maxLaps());
            if (needed >= minM && needed <= motorCap) set.add(needed);
            if (needed + 2 <= motorCap) set.add(Math.max(minM, needed + 2));
        }
        // If user set maxRampTicks, estimate motors needed via perimeter/speed harmonic ramp
        if (req.maxRampTicks() > 0) {
            double perim = 4.0 * (ringSize - 2.0 * d) + 4.0 * Math.sqrt(2.0) * d;
            // Approximate ramp ticks ≈ (perim / M) * ln(peakBeamVelocity)
            int needed = (int) Math.ceil((perim * Math.log(Math.max(2.0, peakBeamVelocity))) / Math.max(1.0, req.maxRampTicks()));
            if (needed >= minM && needed <= motorCap) set.add(needed);
            if (needed * 2 <= motorCap) set.add(Math.max(minM, needed * 2));
        }
        // Balanced midpoints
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
        if (!timeOk) penalty += 50_000.0 + sim.ticksElapsed() * 5.0;
        if (!lapsOk) penalty += 50_000.0 + sim.lapsCompleted() * 20.0;
        if (!motorsOk) penalty += 50_000.0;
        if (!bufferOk) penalty += 20_000.0;

        double area = layout.width() * (double) layout.length();
        double ticks = sim.ticksElapsed();
        double blocks = layout.totalBlocks();
        double motors = layout.count(AcceleratorParts.Kind.MOTOR);

        return penalty + switch (priority) {
            case COMPACT -> area * 12.0 + ticks * 0.25 + motors * 1.5;
            case FAST_RAMP -> ticks * 18.0 + area * 0.8 + motors * 0.5;
            case LOW_COST -> (blocks + motors * 5.0) * 10.0 + area * 2.0 + ticks * 0.1;
            case BALANCED -> area * 3.0 + ticks * 2.0 + motors * 6.0;
        };
    }

    private static CandidateRecord buildPhysicsMinimumFallback(
            Request req, AcceleratorConfig cfg, long peakBeamVelocity, double reqBend,
            AcceleratorSimulation.InjectionMode simMode, boolean ejector
    ) {
        int bestS = 5, bestD = 2;
        int bestOuter = Integer.MAX_VALUE;
        int minD = ejector ? 2 : 1;
        for (int d = minD; d <= 48; d++) {
            int s = minStraightForBend(d, d * Math.sqrt(2.0), reqBend, cfg);
            int outer = s + 2 * d + 2;
            if (outer <= AcceleratorLayout.MAX_DIM && outer < bestOuter) {
                bestOuter = outer;
                bestS = s;
                bestD = d;
            }
        }
        int motors = Math.max(4, countStraightMotorSlots(bestS, ejector, req.includeSensor()) / 2);
        var layout = buildOctagon(bestS, bestD, motors, req, cfg);
        var sim = AcceleratorSimulation.simulate(layout, cfg,
                new AcceleratorSimulation.SimParams(req.targetValue(), simMode,
                        AcceleratorSimulation.SwitchOverride.AUTO_AT_TARGET, false, 12_000, 0));
        return new CandidateRecord(layout, sim, bestS, bestD, layout.count(AcceleratorParts.Kind.MOTOR));
    }

    private record CandidateRecord(AcceleratorLayout layout, AcceleratorSimulation.Result sim, int s, int d, int motors) {}

    /**
     * Constructs a verified chamfered octagon layout with straight arm length {@code s >= 3}
     * and diagonal chamfer steps {@code d >= 1}.
     */
    static AcceleratorLayout buildOctagon(int s, int d, int targetMotors, Request req, AcceleratorConfig cfg) {
        boolean ejector = req.injectionPlan() == InjectionPlan.SWITCH_EJECTOR;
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

        // 1. Place the 4 straight arms initially as RING (guaranteed step=1 connectivity)
        for (int x = xArmStart; x <= xArmEnd; x++) {
            layout.set(x, zTop, AcceleratorParts.Kind.RING);
            layout.set(x, zBot, AcceleratorParts.Kind.RING);
        }
        for (int z = zArmStart; z <= zArmEnd; z++) {
            layout.set(xLeft, z, AcceleratorParts.Kind.RING);
            layout.set(xRight, z, AcceleratorParts.Kind.RING);
        }

        // 2. Place Controller 1 (OUTSIDE top straight -> launches CCW)
        int ctrl1X = xArmStart + s / 2;
        layout.set(ctrl1X, zTop - 1, AcceleratorParts.Kind.CONTROLLER);

        // 3. Place Controller 2 (INSIDE bottom straight -> launches CW) OR Switch-Ring exit spout
        int ctrl2X = xArmStart + s / 2;
        if (ejector) {
            // Bottom-Right corner becomes SWITCH_RING + 1 straight exit ring extending EAST into chamfer recess
            layout.set(xArmEnd, zBot, AcceleratorParts.Kind.SWITCH_RING);
            layout.set(xArmEnd + 1, zBot, AcceleratorParts.Kind.RING);
        } else {
            layout.set(ctrl2X, zBot - 1, AcceleratorParts.Kind.CONTROLLER);
        }

        // 4. Optional Speed Sensor on left straight midpoint (non-corner)
        int sensorZ = zArmStart + s / 2;
        if (req.includeSensor() && s >= 3) {
            layout.set(xLeft, sensorZ, AcceleratorParts.Kind.SENSOR);
        }

        // 5. Place mandatory diagonal guides when D >= 3 so Lap 1 (maxGateDist=2) never loses the particle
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
                    // Use MOTOR guides while within motor budget, else SENSOR guides (still pass-through!)
                    boolean useMotor = req.maxMotors() == 0 || placedMotors < req.maxMotors();
                    layout.set(pt[0], pt[1], useMotor ? AcceleratorParts.Kind.MOTOR : AcceleratorParts.Kind.SENSOR);
                    if (useMotor) placedMotors++;
                }
            }
        }

        // 6. Distribute remaining motors evenly across the 4 straight arm interior slots (never overwriting corners/entry rings/sensor)
        var slots = new ArrayList<int[]>();
        for (int i = 1; i < s - 1; i++) {
            int tx = xArmStart + i;
            if (tx != ctrl1X) slots.add(new int[]{ tx, zTop });
            int bx = xArmStart + i;
            if (ejector || bx != ctrl2X) slots.add(new int[]{ bx, zBot });
            int lz = zArmStart + i;
            if (!req.includeSensor() || lz != sensorZ) slots.add(new int[]{ xLeft, lz });
            int rz = zArmStart + i;
            slots.add(new int[]{ xRight, rz });
        }

        int needed = Math.max(0, targetMotors - placedMotors);
        if (placedMotors == 0 && needed == 0 && !slots.isEmpty()) needed = 1;
        if (!slots.isEmpty() && needed > 0) {
            int toPlace = Math.min(needed, slots.size());
            // Even stride distribution so acceleration & RF draw are balanced around the ring
            for (int i = 0; i < toPlace; i++) {
                int idx = (int) ((long) i * slots.size() / toPlace);
                int[] pos = slots.get(idx);
                layout.set(pos[0], pos[1], AcceleratorParts.Kind.MOTOR);
            }
        }

        // 7. Optional Tachyon Collectors placed near the collision zone (inside ring facing bottom/left/right track)
        if (req.includeTachyonCollectors() && s >= 3) {
            int maxRange = Math.max(2, AcceleratorConfig.tachyonMaxRange(req.targetValue()));
            int offset = Math.min(2, Math.max(1, maxRange - 1));
            int[][] candidates = {
                    { xArmStart + 1, zBot - offset },
                    { xArmEnd - 1, zBot - offset },
                    { xLeft + offset, zArmStart + 1 },
                    { xRight - offset, zArmEnd - 1 }
            };
            for (int[] c : candidates) {
                if (c[0] > 0 && c[0] < w - 1 && c[1] > 1 && c[1] < l - 1
                        && layout.get(c[0], c[1]) == AcceleratorParts.Kind.EMPTY) {
                    layout.set(c[0], c[1], AcceleratorParts.Kind.TACHYON_COLLECTOR);
                }
            }
        }

        return layout;
    }
}
