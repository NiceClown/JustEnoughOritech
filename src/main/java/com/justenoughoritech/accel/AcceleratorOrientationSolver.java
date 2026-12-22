package com.justenoughoritech.accel;

import net.minecraft.core.Direction;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Automatically computes exact Oritech {@code BlockState} properties ({@code facing}, {@code bent},
 * {@code redstone_state}) for every particle accelerator component from 2D grid topology.
 *
 * <p>Exact 8-case 45° bent ring table verified from Oritech {@code AcceleratorParticleLogic.getGateExitDirection}:
 * <ul>
 *   <li>(WEST, SE) -&gt; facing=east, bent=1</li>
 *   <li>(WEST, NE) -&gt; facing=east, bent=2</li>
 *   <li>(EAST, NW) -&gt; facing=west, bent=1</li>
 *   <li>(EAST, SW) -&gt; facing=west, bent=2</li>
 *   <li>(NORTH, SW) -&gt; facing=south, bent=1</li>
 *   <li>(NORTH, SE) -&gt; facing=south, bent=2</li>
 *   <li>(SOUTH, NE) -&gt; facing=north, bent=1</li>
 *   <li>(SOUTH, NW) -&gt; facing=north, bent=2</li>
 * </ul>
 */
public final class AcceleratorOrientationSolver {
    private static final int DEFAULT_MAX_GATE_DIST = 10;

    // 8 compass directions: 0=E, 1=W, 2=S, 3=N, 4=SE, 5=NE, 6=NW, 7=SW
    private static final int E = 0, W = 1, S = 2, N = 3, SE = 4, NE = 5, NW = 6, SW = 7;
    private static final int[] DX = { 1, -1, 0, 0,  1,  1, -1, -1 };
    private static final int[] DZ = { 0,  0, 1, -1, 1, -1, -1,  1 };
    private static final double[] STEP_LEN = { 1, 1, 1, 1, Math.sqrt(2), Math.sqrt(2), Math.sqrt(2), Math.sqrt(2) };

    private record BentSpec(int cardinalDir, int oppositeDir, int diagDir, String facing, String bent) {}

    private static final BentSpec[] BENT_SPECS = {
            new BentSpec(W, E, SE, "east", "1"),
            new BentSpec(W, E, NE, "east", "2"),
            new BentSpec(E, W, NW, "west", "1"),
            new BentSpec(E, W, SW, "west", "2"),
            new BentSpec(N, S, SW, "south", "1"),
            new BentSpec(N, S, SE, "south", "2"),
            new BentSpec(S, N, NE, "north", "1"),
            new BentSpec(S, N, NW, "north", "2")
    };

    private AcceleratorOrientationSolver() {}

    public static Map<String, String> solveCell(
            AcceleratorParts.Kind[] grid,
            int width,
            int length,
            int x,
            int z,
            int maxGateDist
    ) {
        AcceleratorParts.Kind kind = grid[z * width + x];
        if (kind == null || kind == AcceleratorParts.Kind.EMPTY) return Map.of();
        int scanRange = Math.max(2, maxGateDist <= 0 ? DEFAULT_MAX_GATE_DIST : maxGateDist);
        return switch (kind) {
            case RING -> solveRing(grid, width, length, x, z, scanRange, false);
            case SWITCH_RING -> solveRing(grid, width, length, x, z, scanRange, true);
            case MOTOR, SENSOR -> solvePassthrough(grid, width, length, x, z, scanRange);
            case CONTROLLER -> solveController(grid, width, length, x, z);
            case TACHYON_COLLECTOR -> solveCollector(grid, width, length, x, z);
            case EMPTY -> Map.of();
        };
    }

    private static double[] scanTrackDistances(AcceleratorParts.Kind[] grid, int width, int length,
                                               int x, int z, int maxGateDist) {
        double[] dists = new double[8];
        for (int dir = 0; dir < 8; dir++) {
            dists[dir] = Double.POSITIVE_INFINITY;
            int dx = DX[dir], dz = DZ[dir];
            double stepLen = STEP_LEN[dir];
            for (int step = 1; step <= maxGateDist; step++) {
                int nx = x + dx * step;
                int nz = z + dz * step;
                if (nx < 0 || nx >= width || nz < 0 || nz >= length) break;
                AcceleratorParts.Kind k = grid[nz * width + nx];
                if (k == AcceleratorParts.Kind.CONTROLLER || k == AcceleratorParts.Kind.TACHYON_COLLECTOR) break;
                if (k != null && k.isTrackGate()) {
                    dists[dir] = step * stepLen;
                    break;
                }
            }
        }
        return dists;
    }

    private static Map<String, String> solveRing(AcceleratorParts.Kind[] grid, int width, int length,
                                                 int x, int z, int maxGateDist, boolean isSwitch) {
        double[] dist = scanTrackDistances(grid, width, length, x, z, maxGateDist);

        if (isSwitch) {
            // Prefer a 3-way junction (cardinal stem C + straight -C + obtuse diagonal D).
            BentSpec best3 = null;
            double best3Cost = Double.POSITIVE_INFINITY;
            for (BentSpec spec : BENT_SPECS) {
                double c = dist[spec.cardinalDir()], opp = dist[spec.oppositeDir()], d = dist[spec.diagDir()];
                if (Double.isFinite(c) && Double.isFinite(opp) && Double.isFinite(d)) {
                    double cost = c + opp + d;
                    if (cost < best3Cost) {
                        best3Cost = cost;
                        best3 = spec;
                    }
                }
            }
            if (best3 != null) {
                return ringProps(best3.facing(), best3.bent(), "0");
            }
            // Fallback: 2-way bent switch (C + D)
            BentSpec best2 = null;
            double best2Cost = Double.POSITIVE_INFINITY;
            for (BentSpec spec : BENT_SPECS) {
                double c = dist[spec.cardinalDir()], d = dist[spec.diagDir()];
                if (Double.isFinite(c) && Double.isFinite(d)) {
                    double cost = c + d;
                    if (cost < best2Cost) {
                        best2Cost = cost;
                        best2 = spec;
                    }
                }
            }
            if (best2 != null) {
                return ringProps(best2.facing(), best2.bent(), "0");
            }
            return ringProps("east", "1", "0");
        }

        // Normal ring: evaluate straight X, straight Z, and all 8 bent (C, D) pairs by minimum total distance.
        String bestFacing = "east";
        String bestBent = "0";
        double bestCost = Double.POSITIVE_INFINITY;

        if (Double.isFinite(dist[W]) && Double.isFinite(dist[E])) {
            double cost = dist[W] + dist[E];
            if (cost < bestCost) {
                bestCost = cost;
                bestFacing = "east";
                bestBent = "0";
            }
        }
        if (Double.isFinite(dist[N]) && Double.isFinite(dist[S])) {
            double cost = dist[N] + dist[S];
            if (cost < bestCost) {
                bestCost = cost;
                bestFacing = "south";
                bestBent = "0";
            }
        }
        for (BentSpec spec : BENT_SPECS) {
            double c = dist[spec.cardinalDir()], d = dist[spec.diagDir()];
            if (Double.isFinite(c) && Double.isFinite(d)) {
                double cost = c + d;
                // Slight tie-break in favor of straight when equal, otherwise pick shorter distance.
                if (cost + 1e-6 < bestCost) {
                    bestCost = cost;
                    bestFacing = spec.facing();
                    bestBent = spec.bent();
                }
            }
        }

        if (!Double.isFinite(bestCost)) {
            // Single-neighbor or isolated ring fallback: align with nearest cardinal neighbor.
            if (Double.isFinite(dist[N]) || Double.isFinite(dist[S])) {
                bestFacing = "south";
            } else {
                bestFacing = "east";
            }
            bestBent = "0";
        }
        return ringProps(bestFacing, bestBent, "3");
    }

    private static Map<String, String> ringProps(String facing, String bent, String redstoneState) {
        var map = new LinkedHashMap<String, String>(3);
        map.put("facing", facing);
        map.put("bent", bent);
        map.put("redstone_state", redstoneState);
        return Map.copyOf(map);
    }

    /**
     * Oritech's motor and sensor Blockbench models render their glass tube PERPENDICULAR to {@code facing}:
     * X-axis track -&gt; {@code north}; Z-axis track -&gt; {@code east}.
     */
    private static Map<String, String> solvePassthrough(AcceleratorParts.Kind[] grid, int width, int length,
                                                        int x, int z, int maxGateDist) {
        double[] dist = scanTrackDistances(grid, width, length, x, z, maxGateDist);
        double xCost = (Double.isFinite(dist[W]) && Double.isFinite(dist[E])) ? dist[W] + dist[E] : Double.POSITIVE_INFINITY;
        double zCost = (Double.isFinite(dist[N]) && Double.isFinite(dist[S])) ? dist[N] + dist[S] : Double.POSITIVE_INFINITY;
        double d1Cost = (Double.isFinite(dist[NW]) && Double.isFinite(dist[SE])) ? dist[NW] + dist[SE] : Double.POSITIVE_INFINITY;
        double d2Cost = (Double.isFinite(dist[NE]) && Double.isFinite(dist[SW])) ? dist[NE] + dist[SW] : Double.POSITIVE_INFINITY;

        String facing = "north";
        double best = xCost;
        if (zCost < best) {
            best = zCost;
            facing = "east";
        }
        if (d1Cost < best) {
            best = d1Cost;
            facing = "north";
        }
        if (d2Cost < best) {
            best = d2Cost;
            facing = "north";
        }
        if (!Double.isFinite(best)) {
            if (Double.isFinite(dist[N]) || Double.isFinite(dist[S])) {
                facing = "east";
            } else {
                facing = "north";
            }
        }
        return Map.of("facing", facing);
    }

    /**
     * Oritech {@code ParticleAcceleratorBlockEntity.injectParticle()} looks for an {@code accelerator_ring}
     * at {@code ctrlPos.relative(facing.getOpposite())}, so controller {@code facing} points AWAY from its ring.
     */
    private static Map<String, String> solveController(AcceleratorParts.Kind[] grid, int width, int length,
                                                       int x, int z) {
        Direction[] cardinals = { Direction.SOUTH, Direction.NORTH, Direction.EAST, Direction.WEST };
        for (Direction toRing : cardinals) {
            int nx = x + toRing.getStepX();
            int nz = z + toRing.getStepZ();
            if (nx >= 0 && nx < width && nz >= 0 && nz < length) {
                AcceleratorParts.Kind neighbor = grid[nz * width + nx];
                if (neighbor != null && neighbor.isRing()) {
                    return Map.of("facing", toRing.getOpposite().getSerializedName());
                }
            }
        }
        // Fallback: any adjacent track gate
        for (Direction toGate : cardinals) {
            int nx = x + toGate.getStepX();
            int nz = z + toGate.getStepZ();
            if (nx >= 0 && nx < width && nz >= 0 && nz < length) {
                AcceleratorParts.Kind neighbor = grid[nz * width + nx];
                if (neighbor != null && neighbor.isTrackGate()) {
                    return Map.of("facing", toGate.getOpposite().getSerializedName());
                }
            }
        }
        return Map.of("facing", "north");
    }

    /** Points Tachyon Collector front face toward the nearest track gate (collision zone). */
    private static Map<String, String> solveCollector(AcceleratorParts.Kind[] grid, int width, int length,
                                                      int x, int z) {
        int bestDistSq = Integer.MAX_VALUE;
        int bestDx = 0, bestDz = -1;
        for (int tz = 0; tz < length; tz++) {
            for (int tx = 0; tx < width; tx++) {
                AcceleratorParts.Kind k = grid[tz * width + tx];
                if (k == null || !k.isTrackGate()) continue;
                int dx = tx - x;
                int dz = tz - z;
                int dSq = dx * dx + dz * dz;
                if (dSq > 0 && dSq < bestDistSq) {
                    bestDistSq = dSq;
                    bestDx = dx;
                    bestDz = dz;
                }
            }
        }
        String facing;
        if (Math.abs(bestDx) >= Math.abs(bestDz)) {
            facing = bestDx >= 0 ? "east" : "west";
        } else {
            facing = bestDz >= 0 ? "south" : "north";
        }
        return Map.of("facing", facing);
    }

    /** Returns the launch direction vector {@code (dx, dz)} for a controller with the given {@code facing}. */
    public static int[] controllerLaunchVector(Direction facing) {
        Direction launch = facing.getCounterClockWise();
        return new int[]{ launch.getStepX(), launch.getStepZ() };
    }

    /** Returns the entry ring offset {@code (dx, dz)} behind a controller with the given {@code facing}. */
    public static int[] controllerEntryOffset(Direction facing) {
        Direction back = facing.getOpposite();
        return new int[]{ back.getStepX(), back.getStepZ() };
    }

    public static Direction parseDirection(String name, Direction fallback) {
        if (name == null) return fallback;
        return switch (name) {
            case "north" -> Direction.NORTH;
            case "south" -> Direction.SOUTH;
            case "east" -> Direction.EAST;
            case "west" -> Direction.WEST;
            case "up" -> Direction.UP;
            case "down" -> Direction.DOWN;
            default -> fallback;
        };
    }
}
