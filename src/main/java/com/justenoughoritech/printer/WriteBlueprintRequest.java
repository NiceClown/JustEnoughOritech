package com.justenoughoritech.printer;

import com.justenoughoritech.JustEnoughOritech;
import com.justenoughoritech.network.ServerConfigReader;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Objects;
import java.util.Optional;

public record WriteBlueprintRequest(PrinterLayout layout, Optional<BlueprintData.Anchor> anchor, String name) implements CustomPacketPayload {
    public WriteBlueprintRequest {
        Objects.requireNonNull(layout, "layout");
        anchor = anchor == null ? Optional.empty() : anchor;
        name = BlueprintData.sanitizeName(name);
    }

    public WriteBlueprintRequest(PrinterLayout layout, Optional<BlueprintData.Anchor> anchor) {
        this(layout, anchor, "");
    }

    public static final Type<WriteBlueprintRequest> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(JustEnoughOritech.MOD_ID, "write_blueprint"));

    public static final StreamCodec<RegistryFriendlyByteBuf, WriteBlueprintRequest> CODEC = StreamCodec.of(
            (buf, req) -> {
                req.layout().encode(buf);
                buf.writeBoolean(req.anchor().isPresent());
                req.anchor().ifPresent(a -> BlueprintData.Anchor.STREAM_CODEC.encode(buf, a));
                buf.writeUtf(req.name(), BlueprintData.MAX_NAME_LENGTH);
            },
            buf -> {
                var layout = PrinterLayout.decode(buf);
                Optional<BlueprintData.Anchor> anchor = buf.readBoolean()
                        ? Optional.of(BlueprintData.Anchor.STREAM_CODEC.decode(buf))
                        : Optional.empty();
                String name = buf.readUtf(BlueprintData.MAX_NAME_LENGTH);
                return new WriteBlueprintRequest(layout, anchor, name);
            }
    );

    @Override
    public Type<WriteBlueprintRequest> type() {
        return TYPE;
    }

    public static void receive(WriteBlueprintRequest request, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) return;
        var server = player.level().getServer();
        if (server == null) return;
        var settings = ServerConfigReader.read(server);
        boolean valid = request.layout().isAccelerator()
                ? (settings.acceleratorCompatible() && request.layout().resolveAccelerator() != null)
                : (settings.compatible() && request.layout().resolve(settings.maxSize()) != null);
        if (!valid) {
            player.displayClientMessage(Component.translatable("gui.just_enough_oritech.printer_invalid"), true);
            return;
        }
        if (!player.isCreative() && !consumePaper(player.getInventory())) {
            player.displayClientMessage(Component.translatable("gui.just_enough_oritech.blueprint_need_paper"), true);
            return;
        }
        var stack = new ItemStack(PrinterContent.BLUEPRINT.get());
        stack.set(PrinterContent.BLUEPRINT_DATA.get(), new BlueprintData(request.layout(), request.anchor(), request.name()));
        player.getInventory().placeItemBackInInventory(stack);
        player.displayClientMessage(Component.translatable("gui.just_enough_oritech.blueprint_written"), true);
    }

    private static boolean consumePaper(Inventory inventory) {
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            var item = inventory.getItem(i);
            if (item.is(Items.PAPER) && !item.isEmpty()) {
                inventory.removeItem(i, 1);
                return true;
            }
        }
        var offhand = inventory.getItem(Inventory.SLOT_OFFHAND);
        if (offhand.is(Items.PAPER) && !offhand.isEmpty()) {
            inventory.removeItem(Inventory.SLOT_OFFHAND, 1);
            return true;
        }
        return false;
    }
}
