package com.justenoughoritech.accel;

import com.justenoughoritech.printer.BuildableLayout;
import com.justenoughoritech.printer.PrinterLayout;
import com.justenoughoritech.sim.ReactorLayout;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Editable Particle Accelerator track layout ({@code y = 0}) with optional 3D vanilla redstone
 * automation placements ({@code y >= 0}).
 * Every track placement's exact {@code facing}, {@code bent}, and {@code redstone_state} is solved
 * automatically from the transformed 2D topology by {@link AcceleratorOrientationSolver}.
 */
public final class AcceleratorLayout implements BuildableLayout {
    public static final int MAX_DIM = 128;

    private int width = 11;
    private int length = 11;
    private AcceleratorParts.Kind[] cells = new AcceleratorParts.Kind[121];
    private List<ReactorLayout.Placement> extraPlacements = List.of();

    public AcceleratorLayout() {
        Arrays.fill(cells, AcceleratorParts.Kind.EMPTY);
    }

    public AcceleratorLayout(int width, int length) {
        this.width = Math.clamp(width, 1, MAX_DIM);
        this.length = Math.clamp(length, 1, MAX_DIM);
        this.cells = new AcceleratorParts.Kind[this.width * this.length];
        Arrays.fill(this.cells, AcceleratorParts.Kind.EMPTY);
    }

    @Override public String kind() { return PrinterLayout.ACCELERATOR; }
    @Override public int width() { return width; }
    @Override public int height() { return computedHeight(); }
    @Override public int length() { return length; }

    public List<ReactorLayout.Placement> extraPlacements() {
        return extraPlacements;
    }

    public boolean hasRedstone() {
        return !extraPlacements.isEmpty();
    }

    public void setExtraPlacements(List<ReactorLayout.Placement> extras) {
        if (extras == null || extras.isEmpty()) {
            this.extraPlacements = List.of();
            return;
        }
        var filtered = new ArrayList<ReactorLayout.Placement>(extras.size());
        for (var p : extras) {
            if (p != null && p.x() >= 0 && p.x() < width && p.z() >= 0 && p.z() < length && p.y() >= 0 && p.y() < 8) {
                filtered.add(p);
            }
        }
        this.extraPlacements = List.copyOf(filtered);
    }

    private int computedHeight() {
        if (extraPlacements.isEmpty()) return 1;
        int maxY = 0;
        for (var p : extraPlacements) {
            if (p.y() > maxY) maxY = p.y();
        }
        return maxY + 1;
    }

    public AcceleratorParts.Kind get(int x, int z) {
        if (x < 0 || x >= width || z < 0 || z >= length) return AcceleratorParts.Kind.EMPTY;
        return cells[z * width + x];
    }

    public void set(int x, int z, AcceleratorParts.Kind kind) {
        if (x < 0 || x >= width || z < 0 || z >= length) return;
        AcceleratorParts.Kind k = kind == null ? AcceleratorParts.Kind.EMPTY : kind;
        cells[z * width + x] = k;
        if (k != AcceleratorParts.Kind.EMPTY && !extraPlacements.isEmpty()) {
            boolean conflict = false;
            for (var p : extraPlacements) {
                if (p.y() == 0 && p.x() == x && p.z() == z) {
                    conflict = true;
                    break;
                }
            }
            if (conflict) {
                var kept = new ArrayList<ReactorLayout.Placement>(extraPlacements.size());
                for (var p : extraPlacements) {
                    if (!(p.y() == 0 && p.x() == x && p.z() == z)) kept.add(p);
                }
                extraPlacements = List.copyOf(kept);
            }
        }
    }

    public void clear() {
        Arrays.fill(cells, AcceleratorParts.Kind.EMPTY);
        extraPlacements = List.of();
    }

    public void resize(int newWidth, int newLength) {
        newWidth = Math.clamp(newWidth, 1, MAX_DIM);
        newLength = Math.clamp(newLength, 1, MAX_DIM);
        var next = new AcceleratorParts.Kind[newWidth * newLength];
        Arrays.fill(next, AcceleratorParts.Kind.EMPTY);
        for (int z = 0; z < Math.min(length, newLength); z++) {
            for (int x = 0; x < Math.min(width, newWidth); x++) {
                next[z * newWidth + x] = get(x, z);
            }
        }
        width = newWidth;
        length = newLength;
        cells = next;
        if (!extraPlacements.isEmpty()) {
            var kept = new ArrayList<ReactorLayout.Placement>(extraPlacements.size());
            for (var p : extraPlacements) {
                if (p.x() >= 0 && p.x() < newWidth && p.z() >= 0 && p.z() < newLength) {
                    kept.add(p);
                }
            }
            extraPlacements = List.copyOf(kept);
        }
    }

    public AcceleratorLayout copy() {
        var copy = new AcceleratorLayout(width, length);
        System.arraycopy(cells, 0, copy.cells, 0, cells.length);
        copy.extraPlacements = extraPlacements;
        return copy;
    }

    public void replaceWith(AcceleratorLayout other) {
        width = other.width;
        length = other.length;
        cells = other.cells.clone();
        extraPlacements = other.extraPlacements;
    }

    public int count(AcceleratorParts.Kind kind) {
        int n = 0;
        for (var c : cells) if (c == kind) n++;
        return n;
    }

    public int trackBlocks() {
        int n = 0;
        for (var c : cells) if (c != AcceleratorParts.Kind.EMPTY) n++;
        return n;
    }

    public int totalBlocks() {
        return trackBlocks() + extraPlacements.size();
    }

    @Override
    public int buildWidth(Rotation rotation) {
        Rotation rot = rotation == null ? Rotation.NONE : rotation;
        return rot.rotate(Direction.EAST).getAxis() == Direction.Axis.X ? width : length;
    }

    @Override
    public int buildLength(Rotation rotation) {
        Rotation rot = rotation == null ? Rotation.NONE : rotation;
        return rot.rotate(Direction.SOUTH).getAxis() == Direction.Axis.Z ? length : width;
    }

    @Override public int outerWidth(Rotation rotation) { return buildWidth(rotation); }
    @Override public int outerHeight() { return computedHeight(); }
    @Override public int outerLength(Rotation rotation) { return buildLength(rotation); }

    @Override
    public BlockPos buildOrigin(BlockPos corner, Direction face, Rotation rotation) {
        Rotation rot = rotation == null ? Rotation.NONE : rotation;
        return switch (rot) {
            case NONE -> corner;
            case CLOCKWISE_90 -> corner.offset(-(length - 1), 0, 0);
            case CLOCKWISE_180 -> corner.offset(-(width - 1), 0, -(length - 1));
            case COUNTERCLOCKWISE_90 -> corner.offset(0, 0, -(width - 1));
        };
    }

    @Override
    public BlockPos faceOrigin(BlockPos printerPos, Direction face, Rotation rotation) {
        int outerW = outerWidth(rotation);
        int outerL = outerLength(rotation);
        int halfW = outerW / 2;
        int halfL = outerL / 2;
        return switch (face == null ? Direction.UP : face) {
            case UP -> printerPos.offset(-halfW, 1, -halfL);
            case DOWN -> printerPos.offset(-halfW, -1, -halfL);
            case NORTH -> printerPos.offset(-halfW, 0, -outerL);
            case SOUTH -> printerPos.offset(-halfW, 0, 1);
            case WEST -> printerPos.offset(-outerW, 0, -halfL);
            case EAST -> printerPos.offset(1, 0, -halfL);
        };
    }

    public List<ReactorLayout.Placement> placements() {
        return placements(Rotation.NONE, Mirror.NONE, 10);
    }

    @Override
    public List<ReactorLayout.Placement> placements(Rotation rotation, Mirror mirror) {
        return placements(rotation, mirror, 10);
    }

    public List<ReactorLayout.Placement> placements(Rotation rotation, Mirror mirror, int maxGateDist) {
        Rotation rot = rotation == null ? Rotation.NONE : rotation;
        Mirror mir = mirror == null ? Mirror.NONE : mirror;
        int outW = buildWidth(rot);
        int outL = buildLength(rot);
        var transformed = new AcceleratorParts.Kind[outW * outL];
        Arrays.fill(transformed, AcceleratorParts.Kind.EMPTY);
        for (int z = 0; z < length; z++) {
            for (int x = 0; x < width; x++) {
                AcceleratorParts.Kind k = get(x, z);
                if (k == AcceleratorParts.Kind.EMPTY) continue;
                int mx = mir == Mirror.FRONT_BACK ? width - 1 - x : x;
                int mz = mir == Mirror.LEFT_RIGHT ? length - 1 - z : z;
                int tx, tz;
                switch (rot) {
                    case CLOCKWISE_90 -> { tx = length - 1 - mz; tz = mx; }
                    case CLOCKWISE_180 -> { tx = width - 1 - mx; tz = length - 1 - mz; }
                    case COUNTERCLOCKWISE_90 -> { tx = mz; tz = width - 1 - mx; }
                    default -> { tx = mx; tz = mz; }
                }
                transformed[tz * outW + tx] = k;
            }
        }
        var result = new ArrayList<ReactorLayout.Placement>();
        for (int z = 0; z < outL; z++) {
            for (int x = 0; x < outW; x++) {
                AcceleratorParts.Kind k = transformed[z * outW + x];
                if (k == AcceleratorParts.Kind.EMPTY) continue;
                Map<String, String> props = AcceleratorOrientationSolver.solveCell(
                        transformed, outW, outL, x, z, maxGateDist);
                result.add(new ReactorLayout.Placement(x, 0, z, k.blockId(), props));
            }
        }
        if (!extraPlacements.isEmpty()) {
            for (var p : extraPlacements) {
                int mx = mir == Mirror.FRONT_BACK ? width - 1 - p.x() : p.x();
                int mz = mir == Mirror.LEFT_RIGHT ? length - 1 - p.z() : p.z();
                int tx, tz;
                switch (rot) {
                    case CLOCKWISE_90 -> { tx = length - 1 - mz; tz = mx; }
                    case CLOCKWISE_180 -> { tx = width - 1 - mx; tz = length - 1 - mz; }
                    case COUNTERCLOCKWISE_90 -> { tx = mz; tz = width - 1 - mx; }
                    default -> { tx = mx; tz = mz; }
                }
                Map<String, String> props = transformExtraProps(p.properties(), rot, mir);
                result.add(new ReactorLayout.Placement(tx, p.y(), tz, p.blockId(), props));
            }
            // Support-safe build order: ascending Y, solid structural blocks before floor/wall-attached redstone.
            // Reverse order during 3D Printer DECONSTRUCT removes buttons/wires/diodes before their supports.
            result.sort(Comparator.comparingInt(ReactorLayout.Placement::y)
                    .thenComparingInt(p -> isAttachedRedstone(p.blockId()) ? 1 : 0)
                    .thenComparingInt(ReactorLayout.Placement::z)
                    .thenComparingInt(ReactorLayout.Placement::x));
        }
        return List.copyOf(result);
    }

    private static boolean isAttachedRedstone(String blockId) {
        return "minecraft:redstone_wire".equals(blockId)
                || "minecraft:comparator".equals(blockId)
                || "minecraft:repeater".equals(blockId)
                || "minecraft:stone_button".equals(blockId);
    }

    private static Map<String, String> transformExtraProps(Map<String, String> props, Rotation rot, Mirror mir) {
        if (props == null || props.isEmpty()) return Map.of();
        String facingStr = props.get("facing");
        if (facingStr == null) return props;
        Direction dir = Direction.byName(facingStr);
        if (dir == null || dir.getAxis().isVertical()) return props;
        Direction transformed = rot.rotate(mir.mirror(dir));
        if (transformed == dir) return props;
        var copy = new LinkedHashMap<>(props);
        copy.put("facing", transformed.getName());
        return Map.copyOf(copy);
    }

    @Override
    public List<ReactorLayout.Placement> previewPlacements(Rotation rotation, Mirror mirror) {
        return placements(rotation, mirror);
    }

    @Override
    public List<ReactorLayout.Placement> layerPlacements(int layer, Rotation rotation, Mirror mirror) {
        if (extraPlacements.isEmpty()) {
            return layer == 0 ? placements(rotation, mirror) : List.of();
        }
        return placements(rotation, mirror).stream().filter(p -> p.y() == layer).toList();
    }

    public List<String> validationErrors() {
        var errors = new ArrayList<String>();
        if (width < 1 || length < 1 || width > MAX_DIM || length > MAX_DIM) {
            errors.add("gui.just_enough_oritech.dimensions");
        }
        if (count(AcceleratorParts.Kind.CONTROLLER) < 1) {
            errors.add("gui.just_enough_oritech.accel.need_controller");
        }
        if (count(AcceleratorParts.Kind.RING) + count(AcceleratorParts.Kind.SWITCH_RING) < 1) {
            errors.add("gui.just_enough_oritech.accel.need_ring");
        }
        return List.copyOf(errors);
    }

    @Override
    public Map<String, Integer> blockCounts() {
        var counts = new LinkedHashMap<String, Integer>();
        for (var k : cells) {
            if (k == AcceleratorParts.Kind.EMPTY) continue;
            counts.merge(k.blockId(), 1, Integer::sum);
        }
        for (var p : extraPlacements) {
            counts.merge(p.blockId(), 1, Integer::sum);
        }
        return Map.copyOf(counts);
    }

    @Override
    public PrinterLayout toPrinterLayout() {
        return PrinterLayout.from(this);
    }

    public Map<Long, Map<String, String>> solvedPropertiesMap(int maxGateDist) {
        var map = new LinkedHashMap<Long, Map<String, String>>();
        for (int z = 0; z < length; z++) {
            for (int x = 0; x < width; x++) {
                if (get(x, z) != AcceleratorParts.Kind.EMPTY) {
                    map.put(pack(x, z), AcceleratorOrientationSolver.solveCell(cells, width, length, x, z, maxGateDist));
                }
            }
        }
        return map;
    }

    public static long pack(int x, int z) {
        return (((long) x) << 32) | (z & 0xFFFF_FFFFL);
    }
}
