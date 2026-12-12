package com.justenoughoritech.printer;

import com.justenoughoritech.accel.AcceleratorLayout;
import com.justenoughoritech.accel.AcceleratorParts;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * Scans a built in-world Oritech Particle Accelerator on the clicked horizontal plane into an
 * editable {@link AcceleratorLayout} and world {@link BlockPos} anchor.
 */
public final class AcceleratorWorldScanner {
    public record ScannedAccelerator(AcceleratorLayout layout, BlockPos origin) {}

    private static final int MAX_BLOCKS = 4_096;
    private static final int[] DX = { 1, -1, 0, 0, 1, 1, -1, -1 };
    private static final int[] DZ = { 0, 0, 1, -1, 1, -1, -1, 1 };
    private static final double[] STEP_LEN = { 1, 1, 1, 1, Math.sqrt(2), Math.sqrt(2), Math.sqrt(2), Math.sqrt(2) };

    private AcceleratorWorldScanner() {}

    public static Optional<ScannedAccelerator> scan(Level level, BlockPos startPos, int maxGateDist) {
        if (level == null || startPos == null || !level.hasChunkAt(startPos)) return Optional.empty();
        return scan(pos -> {
            if (!level.hasChunkAt(pos)) return AcceleratorParts.Kind.EMPTY;
            return classifyBlockState(level.getBlockState(pos));
        }, startPos, maxGateDist);
    }

    static AcceleratorParts.Kind classifyBlockState(BlockState state) {
        if (state == null || state.isAir()) return AcceleratorParts.Kind.EMPTY;
        var key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (key == null) return AcceleratorParts.Kind.EMPTY;
        String id = key.toString();
        if (AcceleratorParts.RING_BLOCK.equals(id)) {
            String rs = readProperty(state, "redstone_state");
            return (rs != null && !"3".equals(rs))
                    ? AcceleratorParts.Kind.SWITCH_RING
                    : AcceleratorParts.Kind.RING;
        }
        return switch (id) {
            case AcceleratorParts.MOTOR_BLOCK -> AcceleratorParts.Kind.MOTOR;
            case AcceleratorParts.SENSOR_BLOCK -> AcceleratorParts.Kind.SENSOR;
            case AcceleratorParts.CONTROLLER_BLOCK -> AcceleratorParts.Kind.CONTROLLER;
            case AcceleratorParts.COLLECTOR_BLOCK -> AcceleratorParts.Kind.TACHYON_COLLECTOR;
            default -> AcceleratorParts.Kind.EMPTY;
        };
    }

    private static String readProperty(BlockState state, String name) {
        for (Property<?> prop : state.getProperties()) {
            if (prop.getName().equals(name)) {
                return propName(state, prop);
            }
        }
        return null;
    }

    private static <T extends Comparable<T>> String propName(BlockState state, Property<T> prop) {
        return prop.getName(state.getValue(prop));
    }

    /** Pure functional scanner (unit-testable without Minecraft world bootstrap). */
    public static Optional<ScannedAccelerator> scan(Function<BlockPos, AcceleratorParts.Kind> probe,
                                                    BlockPos startPos, int maxGateDist) {
        if (probe == null || startPos == null) return Optional.empty();
        AcceleratorParts.Kind startKind = probe.apply(startPos);
        if (startKind == null || startKind == AcceleratorParts.Kind.EMPTY) return Optional.empty();

        int scanDist = Math.clamp(maxGateDist <= 0 ? 10 : maxGateDist, 2, 16);
        int y = startPos.getY();
        var visited = new HashMap<BlockPos, AcceleratorParts.Kind>();
        var queue = new ArrayDeque<BlockPos>();
        visited.put(startPos.immutable(), startKind);
        queue.add(startPos.immutable());

        int minX = startPos.getX(), maxX = startPos.getX();
        int minZ = startPos.getZ(), maxZ = startPos.getZ();

        while (!queue.isEmpty() && visited.size() < MAX_BLOCKS) {
            BlockPos curr = queue.poll();
            int cx = curr.getX(), cz = curr.getZ();
            for (int dir = 0; dir < 8; dir++) {
                int dx = DX[dir], dz = DZ[dir];
                double stepLen = STEP_LEN[dir];
                for (int step = 1; (int) (step * stepLen) <= scanDist; step++) {
                    int nx = cx + dx * step;
                    int nz = cz + dz * step;
                    if (Math.abs(nx - startPos.getX()) >= AcceleratorLayout.MAX_DIM
                            || Math.abs(nz - startPos.getZ()) >= AcceleratorLayout.MAX_DIM) {
                        break;
                    }
                    BlockPos np = new BlockPos(nx, y, nz);
                    if (visited.containsKey(np)) {
                        // Already found block along this ray; stop ray here
                        break;
                    }
                    AcceleratorParts.Kind k = probe.apply(np);
                    if (k != null && k != AcceleratorParts.Kind.EMPTY) {
                        visited.put(np, k);
                        queue.add(np);
                        if (nx < minX) minX = nx;
                        if (nx > maxX) maxX = nx;
                        if (nz < minZ) minZ = nz;
                        if (nz > maxZ) maxZ = nz;
                        break;
                    }
                }
            }
        }

        // Also capture nearby Tachyon Collectors within 4 blocks of any track block
        var extraCollectors = new HashMap<BlockPos, AcceleratorParts.Kind>();
        for (var entry : visited.entrySet()) {
            if (!entry.getValue().isTrackGate()) continue;
            BlockPos base = entry.getKey();
            for (int dz = -4; dz <= 4; dz++) {
                for (int dx = -4; dx <= 4; dx++) {
                    if (dx == 0 && dz == 0) continue;
                    BlockPos np = new BlockPos(base.getX() + dx, y, base.getZ() + dz);
                    if (visited.containsKey(np) || extraCollectors.containsKey(np)) continue;
                    if (probe.apply(np) == AcceleratorParts.Kind.TACHYON_COLLECTOR) {
                        extraCollectors.put(np, AcceleratorParts.Kind.TACHYON_COLLECTOR);
                        if (np.getX() < minX) minX = np.getX();
                        if (np.getX() > maxX) maxX = np.getX();
                        if (np.getZ() < minZ) minZ = np.getZ();
                        if (np.getZ() > maxZ) maxZ = np.getZ();
                    }
                }
            }
        }
        visited.putAll(extraCollectors);

        int width = maxX - minX + 1;
        int length = maxZ - minZ + 1;
        if (width < 1 || length < 1 || width > AcceleratorLayout.MAX_DIM || length > AcceleratorLayout.MAX_DIM) {
            return Optional.empty();
        }

        var layout = new AcceleratorLayout(width, length);
        for (var entry : visited.entrySet()) {
            BlockPos p = entry.getKey();
            layout.set(p.getX() - minX, p.getZ() - minZ, entry.getValue());
        }
        if (!layout.validationErrors().isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new ScannedAccelerator(layout, new BlockPos(minX, y, minZ)));
    }
}
