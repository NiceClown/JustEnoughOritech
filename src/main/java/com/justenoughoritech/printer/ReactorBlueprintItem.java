package com.justenoughoritech.printer;

import com.justenoughoritech.accel.AcceleratorParts;
import com.justenoughoritech.network.ServerConfigReader;
import com.justenoughoritech.sim.ReactorLayout;
import com.justenoughoritech.sim.ReactorParts;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;

import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;

public final class ReactorBlueprintItem extends Item {
    public static volatile BiConsumer<ItemStack, Boolean> clientUseHandler;
    public static volatile Function<PrinterLayout, Component> clientStatsSupplier;

    public ReactorBlueprintItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        var data = stack.get(PrinterContent.BLUEPRINT_DATA.get());
        if (data == null) return InteractionResultHolder.pass(stack);
        if (level.isClientSide()) {
            var handler = clientUseHandler;
            if (handler != null) handler.accept(stack, player.isSecondaryUseActive());
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    @Override
    public Component getName(ItemStack stack) {
        var data = stack.get(PrinterContent.BLUEPRINT_DATA.get());
        if (data != null && !data.name().isBlank()) {
            return Component.translatable("item.just_enough_oritech.reactor_blueprint_named", data.name());
        }
        return super.getName(stack);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var player = context.getPlayer();
        var level = context.getLevel();
        var pos = context.getClickedPos();
        if (player == null || !player.isSecondaryUseActive()) return InteractionResult.PASS;
        var key = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
        if (key == null) return InteractionResult.PASS;
        String id = key.toString();

        boolean isReactorController = ReactorLayout.CONTROLLER.equals(id);
        boolean isAcceleratorPart = AcceleratorParts.isAcceleratorBlockId(id);
        if (!isReactorController && !isAcceleratorPart) {
            return InteractionResult.PASS;
        }
        if (level.isClientSide() || !(level instanceof ServerLevel server)) {
            return InteractionResult.SUCCESS;
        }
        var settings = ServerConfigReader.read(server.getServer());

        if (isAcceleratorPart) {
            if (!settings.acceleratorCompatible()) {
                player.displayClientMessage(Component.translatable("gui.just_enough_oritech.accel.scan_failed"), true);
                return InteractionResult.CONSUME;
            }
            var scannedOpt = AcceleratorWorldScanner.scan(server, pos, settings.acceleratorConfig().maxGateDist());
            if (scannedOpt.isEmpty()) {
                player.displayClientMessage(Component.translatable("gui.just_enough_oritech.accel.scan_failed"), true);
                return InteractionResult.CONSUME;
            }
            var scanned = scannedOpt.get();
            var stack = context.getItemInHand();
            var existing = stack.get(PrinterContent.BLUEPRINT_DATA.get());
            String label = existing != null && !existing.name().isBlank()
                    ? existing.name()
                    : "Accel " + scanned.layout().width() + "x" + scanned.layout().length();
            var nextData = new BlueprintData(
                    PrinterLayout.from(scanned.layout()),
                    Optional.of(new BlueprintData.Anchor(server.dimension().location(), scanned.origin(), Rotation.NONE)),
                    label);
            stack.set(PrinterContent.BLUEPRINT_DATA.get(), nextData);
            server.playSound(null, pos, SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, SoundSource.PLAYERS, 0.7f, 1.15f);
            player.displayClientMessage(Component.translatable("gui.just_enough_oritech.accel.scanned",
                    scanned.layout().width(), scanned.layout().length(), scanned.layout().totalBlocks()), true);
            return InteractionResult.SUCCESS;
        }

        if (!settings.compatible()) {
            player.displayClientMessage(Component.translatable("gui.just_enough_oritech.blueprint_scan_failed"), true);
            return InteractionResult.CONSUME;
        }
        var resultOpt = ReactorWorldScanner.scan(server, pos, settings.maxSize());
        if (resultOpt.isEmpty()) {
            player.displayClientMessage(Component.translatable("gui.just_enough_oritech.blueprint_scan_failed"), true);
            return InteractionResult.CONSUME;
        }
        var scanned = resultOpt.get();
        var stack = context.getItemInHand();
        var existing = stack.get(PrinterContent.BLUEPRINT_DATA.get());
        String label = existing != null && !existing.name().isBlank()
                ? existing.name()
                : scanned.layout().width() + "x" + scanned.layout().length() + "x" + scanned.layout().height();
        var nextData = new BlueprintData(
                PrinterLayout.from(scanned.layout()),
                Optional.of(new BlueprintData.Anchor(server.dimension().location(), scanned.origin(), Rotation.NONE)),
                label);
        stack.set(PrinterContent.BLUEPRINT_DATA.get(), nextData);
        server.playSound(null, pos, SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, SoundSource.PLAYERS, 0.7f, 1.1f);
        player.displayClientMessage(Component.translatable("gui.just_enough_oritech.blueprint_scanned",
                scanned.layout().width(), scanned.layout().length(), scanned.layout().height()), true);
        return InteractionResult.SUCCESS;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context,
                                List<Component> lines, TooltipFlag flags) {
        super.appendHoverText(stack, context, lines, flags);
        var data = stack.get(PrinterContent.BLUEPRINT_DATA.get());
        if (data == null) {
            lines.add(Component.translatable("gui.just_enough_oritech.blueprint_empty").withStyle(ChatFormatting.GRAY));
            lines.add(Component.translatable("gui.just_enough_oritech.blueprint_scan_hint").withStyle(ChatFormatting.DARK_GRAY));
            return;
        }
        var layout = data.layout();
        if (layout.isAccelerator()) {
            lines.add(Component.translatable("gui.just_enough_oritech.accel.blueprint_size",
                    layout.width(), layout.length(), Stats.totalBlocks(layout)).withStyle(ChatFormatting.AQUA));
        } else {
            lines.add(Component.translatable("gui.just_enough_oritech.blueprint_size",
                    layout.width(), layout.length(), layout.height(), layout.ports()).withStyle(ChatFormatting.AQUA));
        }
        if (data.anchor().isPresent()) {
            var anchor = data.anchor().get();
            lines.add(Component.translatable("gui.just_enough_oritech.blueprint_anchored",
                    anchor.origin().getX(), anchor.origin().getY(), anchor.origin().getZ(),
                    BlueprintData.rotationDegrees(anchor.rotation())).withStyle(ChatFormatting.GREEN));
        } else {
            lines.add(Component.translatable("gui.just_enough_oritech.blueprint_unanchored").withStyle(ChatFormatting.YELLOW));
        }
        lines.add(Component.translatable("gui.just_enough_oritech.blueprint_hint").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("gui.just_enough_oritech.blueprint_scan_hint").withStyle(ChatFormatting.DARK_GRAY));
        if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient() && net.minecraft.client.gui.screens.Screen.hasShiftDown()) {
            var supplier = clientStatsSupplier;
            Component stats = supplier != null ? supplier.apply(layout) : null;
            if (stats == null) {
                stats = Component.translatable("gui.just_enough_oritech.blueprint_stats_blocks", Stats.totalBlocks(layout))
                        .withStyle(ChatFormatting.GOLD);
            }
            lines.add(stats);
            lines.add(Component.translatable("gui.just_enough_oritech.blueprint_use_hint").withStyle(ChatFormatting.GRAY));
        } else {
            lines.add(Component.translatable("gui.just_enough_oritech.blueprint_shift_hint").withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    /** Pure server-safe blueprint statistics helpers (kept nested to avoid initializing {@link Item} in unit tests). */
    public static final class Stats {
        private Stats() {}

        public static long totalBlocks(ReactorLayout layout) {
            if (layout == null) return 0L;
            long total = 0L;
            for (int count : layout.blockCounts().values()) total += count;
            return total;
        }

        public static long totalBlocks(PrinterLayout layout) {
            if (layout == null || layout.width() < 1 || layout.length() < 1 || layout.height() < 1) return 0L;
            long nonEmpty = 0L;
            for (String cell : layout.cells()) {
                if (cell != null && !cell.isEmpty()) nonEmpty++;
            }
            if (layout.isAccelerator()) {
                return nonEmpty + layout.extras().size();
            }
            long outer = (long) (layout.width() + 2) * (layout.length() + 2) * (layout.height() + 2);
            long inner = (long) layout.width() * layout.length() * layout.height();
            return (outer - inner) + nonEmpty * layout.height();
        }

        public static long estimatedRawRf(ReactorLayout layout, int rfPerPulse) {
            if (layout == null || rfPerPulse <= 0) return 0L;
            int w = layout.width(), l = layout.length(), h = layout.height();
            long totalPulsesPerLayer = 0L;
            for (int z = 0; z < l; z++) {
                for (int x = 0; x < w; x++) {
                    var part = layout.get(x, z);
                    if (part.kind() != ReactorParts.Kind.ROD) continue;
                    long pulses = part.pulses();
                    if (x > 0) pulses += neighborPulseBonus(part, layout.get(x - 1, z));
                    if (x + 1 < w) pulses += neighborPulseBonus(part, layout.get(x + 1, z));
                    if (z > 0) pulses += neighborPulseBonus(part, layout.get(x, z - 1));
                    if (z + 1 < l) pulses += neighborPulseBonus(part, layout.get(x, z + 1));
                    totalPulsesPerLayer += pulses;
                }
            }
            return totalPulsesPerLayer * rfPerPulse * h;
        }

        private static int neighborPulseBonus(ReactorParts.Part rod, ReactorParts.Part neighbor) {
            return switch (neighbor.kind()) {
                case ROD -> neighbor.rodCount();
                case REFLECTOR -> rod.rodCount();
                default -> 0;
            };
        }
    }
}
