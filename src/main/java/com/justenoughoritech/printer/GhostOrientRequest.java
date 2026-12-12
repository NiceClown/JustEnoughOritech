package com.justenoughoritech.printer;

import com.justenoughoritech.JustEnoughOritech;
import com.justenoughoritech.accel.AcceleratorParts;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Play-to-server assist packet sent when a player manually places a matching block inside an active
 * ghost projection cell so its exact orientation ({@code facing}, {@code bent}, {@code redstone_state})
 * is applied automatically without manual right-clicking.
 */
public record GhostOrientRequest(
        BlockPos pos,
        String blockId,
        Map<String, String> properties
) implements CustomPacketPayload {
    static final int MAX_PROPERTIES = 8;
    static final int MAX_KEY_LEN = 32;
    static final int MAX_ID_LEN = 128;
    static final double MAX_ASSIST_RANGE = 12.0;

    public GhostOrientRequest {
        if (pos == null) throw new IllegalArgumentException("pos is required");
        blockId = blockId == null ? "" : blockId;
        properties = properties == null || properties.isEmpty() ? Map.of() : Map.copyOf(properties);
    }

    public static final Type<GhostOrientRequest> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(JustEnoughOritech.MOD_ID, "ghost_orient"));

    public static final StreamCodec<RegistryFriendlyByteBuf, GhostOrientRequest> CODEC = StreamCodec.of(
            (buf, req) -> {
                buf.writeBlockPos(req.pos());
                buf.writeUtf(req.blockId(), MAX_ID_LEN);
                int count = Math.min(req.properties().size(), MAX_PROPERTIES);
                buf.writeVarInt(count);
                int i = 0;
                for (var entry : req.properties().entrySet()) {
                    if (i++ >= count) break;
                    buf.writeUtf(entry.getKey(), MAX_KEY_LEN);
                    buf.writeUtf(entry.getValue(), MAX_KEY_LEN);
                }
            },
            buf -> {
                BlockPos pos = buf.readBlockPos();
                String id = buf.readUtf(MAX_ID_LEN);
                int count = buf.readVarInt();
                if (count < 0 || count > MAX_PROPERTIES) {
                    throw new IllegalArgumentException("Invalid ghost orient property count: " + count);
                }
                var props = new LinkedHashMap<String, String>(count);
                for (int i = 0; i < count; i++) {
                    String k = buf.readUtf(MAX_KEY_LEN);
                    String v = buf.readUtf(MAX_KEY_LEN);
                    props.put(k, v);
                }
                return new GhostOrientRequest(pos, id, props);
            }
    );

    @Override
    public Type<GhostOrientRequest> type() {
        return TYPE;
    }

    public static void receive(GhostOrientRequest request, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) return;
        if (!(player.level() instanceof ServerLevel level)) return;
        apply(level, player, request.pos(), request.blockId(), request.properties());
    }

    /**
     * Validates security invariants and applies exact ghost properties onto an already-placed matching block.
     * Never creates or transmutes blocks; only updates whitelisted orientation properties within interaction range.
     */
    public static boolean apply(ServerLevel level, ServerPlayer player, BlockPos pos,
                                String blockId, Map<String, String> properties) {
        if (level == null || player == null || pos == null || properties == null || properties.isEmpty()) return false;
        if (!PlacementStates.isOrientableBlock(blockId)) return false;
        if (!pos.closerToCenterThan(player.position(), MAX_ASSIST_RANGE)) return false;
        if (!level.hasChunkAt(pos) || !level.mayInteract(player, pos)) return false;

        Identifier id = Identifier.tryParse(blockId);
        if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) return false;
        Block expectedBlock = BuiltInRegistries.BLOCK.getValue(id);
        BlockState current = level.getBlockState(pos);
        if (!current.is(expectedBlock)) return false;

        Map<String, String> effective = adjustForRedstone(level, pos, blockId, properties);
        BlockState desired = PlacementStates.applyProperties(current, effective);
        if (desired.equals(current)) return false;

        boolean updated = level.setBlock(pos, desired, Block.UPDATE_ALL);
        if (updated && AcceleratorParts.isAcceleratorBlockId(blockId)) {
            PlacementStates.resetAcceleratorCache(pos);
        }
        return updated;
    }

    /** Respects live redstone power when placing a switch ring so it does not fight neighbor redstone. */
    private static Map<String, String> adjustForRedstone(ServerLevel level, BlockPos pos,
                                                         String blockId, Map<String, String> props) {
        if (AcceleratorParts.RING_BLOCK.equals(blockId)
                && "0".equals(props.get("redstone_state"))
                && ("1".equals(props.get("bent")) || "2".equals(props.get("bent")))
                && level.hasNeighborSignal(pos)) {
            var adjusted = new LinkedHashMap<>(props);
            adjusted.put("redstone_state", props.get("bent"));
            adjusted.put("bent", "0");
            return adjusted;
        }
        return props;
    }
}
