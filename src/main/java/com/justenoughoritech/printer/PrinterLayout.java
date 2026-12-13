package com.justenoughoritech.printer;

import com.justenoughoritech.accel.AcceleratorLayout;
import com.justenoughoritech.accel.AcceleratorParts;
import com.justenoughoritech.sim.ReactorLayout;
import com.justenoughoritech.sim.ReactorParts;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

public record PrinterLayout(String kind, int width, int length, int height, int ports,
                            List<String> cells, List<ReactorLayout.Placement> extras) {
    public static final String REACTOR = "reactor";
    public static final String ACCELERATOR = "accelerator";
    public static final int LIMIT = 256;
    public static final int MAX_ACCEL_HEIGHT = 8;
    public static final int MAX_EXTRAS = 512;
    private static final int MAX_PALETTE = 128;
    private static final int MAX_EXTRA_PROPS = 8;

    /** Strict whitelist of vanilla redstone & support blocks permitted in accelerator blueprints. */
    public static final Set<String> ALLOWED_ACCEL_EXTRAS = Set.of(
            "minecraft:dropper",
            "minecraft:comparator",
            "minecraft:repeater",
            "minecraft:redstone_wire",
            "minecraft:redstone_block",
            "minecraft:stone_button",
            "minecraft:smooth_stone"
    );

    private static final Codec<ReactorLayout.Placement> EXTRA_CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.intRange(0, LIMIT - 1).fieldOf("x").forGetter(ReactorLayout.Placement::x),
            Codec.intRange(0, MAX_ACCEL_HEIGHT - 1).fieldOf("y").forGetter(ReactorLayout.Placement::y),
            Codec.intRange(0, LIMIT - 1).fieldOf("z").forGetter(ReactorLayout.Placement::z),
            Codec.STRING.fieldOf("block").forGetter(ReactorLayout.Placement::blockId),
            Codec.unboundedMap(Codec.STRING, Codec.STRING).optionalFieldOf("props", Map.of())
                    .forGetter(ReactorLayout.Placement::properties)
    ).apply(i, ReactorLayout.Placement::new));

    public static final Codec<PrinterLayout> CODEC = RecordCodecBuilder.<PrinterLayout>create(i -> i.group(
            Codec.STRING.optionalFieldOf("kind", REACTOR).forGetter(PrinterLayout::kind),
            Codec.intRange(1, LIMIT).fieldOf("width").forGetter(PrinterLayout::width),
            Codec.intRange(1, LIMIT).fieldOf("length").forGetter(PrinterLayout::length),
            Codec.intRange(1, LIMIT).fieldOf("height").forGetter(PrinterLayout::height),
            Codec.intRange(0, ReactorLayout.maxEnergyPorts(LIMIT, LIMIT, LIMIT)).fieldOf("ports").forGetter(PrinterLayout::ports),
            Codec.STRING.listOf().fieldOf("cells").forGetter(PrinterLayout::cells),
            EXTRA_CODEC.listOf().optionalFieldOf("extras", List.of()).forGetter(PrinterLayout::extras)
    ).apply(i, PrinterLayout::new)).validate(layout -> {
        if (layout.isReactor() && layout.ports() < 1) {
            return com.mojang.serialization.DataResult.error(() -> "Reactor blueprint requires at least 1 energy port");
        }
        return com.mojang.serialization.DataResult.success(layout);
    });

    /** Backward-compatible 5-arg constructor for Reactor layouts. */
    public PrinterLayout(int width, int length, int height, int ports, List<String> cells) {
        this(REACTOR, width, length, height, ports, cells, List.of());
    }

    /** Backward-compatible 6-arg constructor without auxiliary redstone placements. */
    public PrinterLayout(String kind, int width, int length, int height, int ports, List<String> cells) {
        this(kind, width, length, height, ports, cells, List.of());
    }

    public PrinterLayout {
        kind = ACCELERATOR.equals(kind) ? ACCELERATOR : REACTOR;
        cells = cells == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(cells));
        extras = extras == null || extras.isEmpty() ? List.of() : List.copyOf(extras);
    }

    public boolean isAccelerator() {
        return ACCELERATOR.equals(kind);
    }

    public boolean isReactor() {
        return REACTOR.equals(kind);
    }

    public static PrinterLayout from(ReactorLayout layout) {
        var cells = new ArrayList<String>();
        for (int z = 0; z < layout.length(); z++)
            for (int x = 0; x < layout.width(); x++) cells.add(layout.get(x, z).id());
        return new PrinterLayout(REACTOR, layout.width(), layout.length(), layout.height(), layout.energyPorts(), List.copyOf(cells));
    }

    public static PrinterLayout from(AcceleratorLayout layout) {
        var cells = new ArrayList<String>(layout.width() * layout.length());
        for (int z = 0; z < layout.length(); z++)
            for (int x = 0; x < layout.width(); x++) cells.add(layout.get(x, z).cellId());
        return new PrinterLayout(ACCELERATOR, layout.width(), layout.length(), layout.height(), 0,
                List.copyOf(cells), layout.extraPlacements());
    }

    public BuildableLayout resolveBuildable(int maxReactorSize) {
        return isAccelerator() ? resolveAccelerator() : resolve(maxReactorSize);
    }

    public BuildableLayout resolveBuildableDraft(int maxReactorSize) {
        return isAccelerator() ? resolveAcceleratorDraft() : resolveDraft(maxReactorSize);
    }

    public AcceleratorLayout resolveAccelerator() {
        var layout = resolveAcceleratorDraft();
        return layout != null && layout.validationErrors().isEmpty() ? layout : null;
    }

    public AcceleratorLayout resolveAcceleratorDraft() {
        if (!isAccelerator() || width < 1 || length < 1 || height < 1 || height > MAX_ACCEL_HEIGHT
                || width > AcceleratorLayout.MAX_DIM || length > AcceleratorLayout.MAX_DIM
                || cells.size() != width * length || extras.size() > MAX_EXTRAS) {
            return null;
        }
        var layout = new AcceleratorLayout(width, length);
        for (int z = 0; z < length; z++) {
            for (int x = 0; x < width; x++) {
                String id = cells.get(z * width + x);
                AcceleratorParts.Kind k = AcceleratorParts.Kind.fromCellId(id);
                if (k == null) return null;
                layout.set(x, z, k);
            }
        }
        if (!extras.isEmpty()) {
            for (var extra : extras) {
                if (extra == null || !ALLOWED_ACCEL_EXTRAS.contains(extra.blockId())) return null;
                if (extra.x() < 0 || extra.x() >= width || extra.y() < 0 || extra.y() >= height
                        || extra.z() < 0 || extra.z() >= length) {
                    return null;
                }
                if (extra.y() == 0 && layout.get(extra.x(), extra.z()) != AcceleratorParts.Kind.EMPTY) {
                    return null;
                }
            }
            layout.setExtraPlacements(extras);
        }
        return layout;
    }

    public ReactorLayout resolve(int maxSize) {
        return resolve(maxSize, discoveredParts());
    }

    ReactorLayout resolve(int maxSize, Map<String, ReactorParts.Part> parts) {
        var layout = resolveDraft(maxSize, parts);
        return layout != null && layout.validationErrors(Math.min(maxSize, LIMIT)).isEmpty() ? layout : null;
    }

    public ReactorLayout resolveDraft(int maxSize) {
        return resolveDraft(maxSize, discoveredParts());
    }

    ReactorLayout resolveDraft(int maxSize, Map<String, ReactorParts.Part> parts) {
        if (isAccelerator()) return null;
        int limit = Math.min(maxSize, LIMIT);
        if (width < 1 || length < 1 || height < 1 || width > limit || length > limit || height > limit
                || ports < 1 || ports > ReactorLayout.maxEnergyPorts(width, length, height)
                || cells.size() != width * length) return null;
        var layout = new ReactorLayout();
        layout.resize(width, length, limit);
        layout.setHeight(height, limit);
        layout.setEnergyPorts(ports);
        for (int z = 0; z < length; z++) for (int x = 0; x < width; x++) {
            String cellId = cells.get(z * width + x);
            var part = cellId == null ? null : parts.get(cellId);
            if (part == null) return null;
            layout.set(x, z, part);
        }
        return layout;
    }

    private static Map<String, ReactorParts.Part> discoveredParts() {
        return ReactorParts.discover().stream().collect(Collectors.toMap(ReactorParts.Part::id, Function.identity()));
    }

    public static PrinterLayout decode(RegistryFriendlyByteBuf buf) {
        String kind = buf.readUtf(32);
        if (!REACTOR.equals(kind) && !ACCELERATOR.equals(kind)) {
            throw new IllegalArgumentException("Invalid printer layout kind: " + kind);
        }
        int w = buf.readVarInt(), l = buf.readVarInt(), h = buf.readVarInt(), ports = buf.readVarInt();
        int minPorts = ACCELERATOR.equals(kind) ? 0 : 1;
        if (w < 1 || w > LIMIT || l < 1 || l > LIMIT || h < 1 || h > LIMIT
                || ports < minPorts || ports > ReactorLayout.maxEnergyPorts(w, l, h)) {
            throw new IllegalArgumentException("Invalid printer dimensions");
        }
        int size = buf.readVarInt();
        if (size < 1 || size > MAX_PALETTE) throw new IllegalArgumentException("Invalid printer palette");
        var palette = new ArrayList<String>(size);
        for (int i = 0; i < size; i++) palette.add(buf.readUtf(128));
        var cells = new ArrayList<String>(w * l);
        for (int i = 0; i < w * l; i++) {
            int index = buf.readUnsignedByte();
            if (index >= size) throw new IllegalArgumentException("Invalid printer block index");
            cells.add(palette.get(index));
        }
        int extraCount = buf.readVarInt();
        if (extraCount < 0 || extraCount > MAX_EXTRAS) {
            throw new IllegalArgumentException("Invalid printer extra count: " + extraCount);
        }
        if (!ACCELERATOR.equals(kind) && extraCount > 0) {
            throw new IllegalArgumentException("Reactor blueprint cannot contain auxiliary placements");
        }
        var extras = extraCount == 0 ? List.<ReactorLayout.Placement>of() : new ArrayList<ReactorLayout.Placement>(extraCount);
        for (int i = 0; i < extraCount; i++) {
            int ex = buf.readVarInt();
            int ey = buf.readVarInt();
            int ez = buf.readVarInt();
            String blockId = buf.readUtf(128);
            if (!ALLOWED_ACCEL_EXTRAS.contains(blockId)) {
                throw new IllegalArgumentException("Disallowed auxiliary block: " + blockId);
            }
            if (ex < 0 || ex >= w || ey < 0 || ey >= h || ey >= MAX_ACCEL_HEIGHT || ez < 0 || ez >= l) {
                throw new IllegalArgumentException("Out-of-bounds auxiliary block position");
            }
            int propCount = buf.readVarInt();
            if (propCount < 0 || propCount > MAX_EXTRA_PROPS) {
                throw new IllegalArgumentException("Invalid auxiliary property count: " + propCount);
            }
            Map<String, String> props = propCount == 0 ? Map.of() : new LinkedHashMap<>(propCount);
            for (int p = 0; p < propCount; p++) {
                props.put(buf.readUtf(32), buf.readUtf(32));
            }
            extras.add(new ReactorLayout.Placement(ex, ey, ez, blockId, props));
        }
        return new PrinterLayout(kind, w, l, h, ports, List.copyOf(cells), extras);
    }

    public void encode(RegistryFriendlyByteBuf buf) {
        int minPorts = isAccelerator() ? 0 : 1;
        if (width < 1 || width > LIMIT || length < 1 || length > LIMIT || height < 1 || height > LIMIT
                || ports < minPorts || ports > ReactorLayout.maxEnergyPorts(width, length, height)
                || cells.size() != width * length || extras.size() > MAX_EXTRAS) {
            throw new IllegalArgumentException("Invalid printer layout");
        }
        if (!isAccelerator() && !extras.isEmpty()) {
            throw new IllegalArgumentException("Reactor blueprint cannot contain auxiliary placements");
        }
        var palette = new LinkedHashMap<String, Integer>();
        for (String cell : cells) {
            if (cell == null) throw new IllegalArgumentException("Invalid printer block id");
            palette.computeIfAbsent(cell, key -> palette.size());
        }
        if (palette.isEmpty() || palette.size() > MAX_PALETTE) {
            throw new IllegalArgumentException("Invalid printer palette");
        }
        buf.writeUtf(kind, 32);
        buf.writeVarInt(width);
        buf.writeVarInt(length);
        buf.writeVarInt(height);
        buf.writeVarInt(ports);
        buf.writeVarInt(palette.size());
        for (String id : palette.keySet()) buf.writeUtf(id, 128);
        for (String cell : cells) buf.writeByte(palette.get(cell));
        buf.writeVarInt(extras.size());
        for (var extra : extras) {
            if (extra == null || !ALLOWED_ACCEL_EXTRAS.contains(extra.blockId())) {
                throw new IllegalArgumentException("Disallowed auxiliary block");
            }
            if (extra.x() < 0 || extra.x() >= width || extra.y() < 0 || extra.y() >= height
                    || extra.y() >= MAX_ACCEL_HEIGHT || extra.z() < 0 || extra.z() >= length) {
                throw new IllegalArgumentException("Out-of-bounds auxiliary block position");
            }
            buf.writeVarInt(extra.x());
            buf.writeVarInt(extra.y());
            buf.writeVarInt(extra.z());
            buf.writeUtf(extra.blockId(), 128);
            int propCount = Math.min(extra.properties().size(), MAX_EXTRA_PROPS);
            buf.writeVarInt(propCount);
            int written = 0;
            for (var entry : extra.properties().entrySet()) {
                if (written++ >= propCount) break;
                buf.writeUtf(entry.getKey(), 32);
                buf.writeUtf(entry.getValue(), 32);
            }
        }
    }
}
