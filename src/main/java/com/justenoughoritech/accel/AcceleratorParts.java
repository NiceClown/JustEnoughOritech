package com.justenoughoritech.accel;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;

import java.util.List;

/** Particle accelerator part definitions and cell serialization IDs. */
public final class AcceleratorParts {
    public static final String RING_BLOCK = "oritech:accelerator_ring";
    public static final String SWITCH_CELL = "oritech:accelerator_ring#switch";
    public static final String MOTOR_BLOCK = "oritech:accelerator_motor";
    public static final String SENSOR_BLOCK = "oritech:accelerator_sensor";
    public static final String CONTROLLER_BLOCK = "oritech:accelerator_controller";
    public static final String COLLECTOR_BLOCK = "oritech:particle_collector_block";

    public enum Kind {
        EMPTY("", "", 0x00000000),
        RING(RING_BLOCK, RING_BLOCK, 0xFF35B8CC),
        SWITCH_RING(SWITCH_CELL, RING_BLOCK, 0xFFE83A6F),
        MOTOR(MOTOR_BLOCK, MOTOR_BLOCK, 0xFFF2CF42),
        SENSOR(SENSOR_BLOCK, SENSOR_BLOCK, 0xFF8C7AFF),
        CONTROLLER(CONTROLLER_BLOCK, CONTROLLER_BLOCK, 0xFFFF6E4A),
        TACHYON_COLLECTOR(COLLECTOR_BLOCK, COLLECTOR_BLOCK, 0xFFD95BFF);

        private final String cellId;
        private final String blockId;
        private final int color;

        Kind(String cellId, String blockId, int color) {
            this.cellId = cellId;
            this.blockId = blockId;
            this.color = color;
        }

        public String cellId() { return cellId; }
        public String blockId() { return blockId; }
        public int color() { return color; }

        public boolean isTrackGate() {
            return this == RING || this == SWITCH_RING || this == MOTOR || this == SENSOR;
        }

        public boolean isRing() {
            return this == RING || this == SWITCH_RING;
        }

        public static Kind fromCellId(String id) {
            if (id == null || id.isEmpty()) return EMPTY;
            for (Kind kind : values()) {
                if (kind.cellId.equals(id)) return kind;
            }
            return null;
        }
    }

    public static final List<Kind> PALETTE = List.of(
            Kind.RING,
            Kind.SWITCH_RING,
            Kind.MOTOR,
            Kind.SENSOR,
            Kind.CONTROLLER,
            Kind.TACHYON_COLLECTOR
    );

    private AcceleratorParts() {}

    public static Block blockFor(Kind kind) {
        if (kind == null || kind == Kind.EMPTY) return null;
        ResourceLocation id = ResourceLocation.tryParse(kind.blockId());
        if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) return null;
        return BuiltInRegistries.BLOCK.get(id);
    }

    public static ItemStack iconFor(Kind kind) {
        Block block = blockFor(kind);
        if (block == null) return ItemStack.EMPTY;
        Item item = block.asItem();
        return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    public static boolean isAcceleratorBlockId(String blockId) {
        return RING_BLOCK.equals(blockId)
                || MOTOR_BLOCK.equals(blockId)
                || SENSOR_BLOCK.equals(blockId)
                || CONTROLLER_BLOCK.equals(blockId)
                || COLLECTOR_BLOCK.equals(blockId);
    }
}
