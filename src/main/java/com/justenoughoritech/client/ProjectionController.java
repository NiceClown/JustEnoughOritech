package com.justenoughoritech.client;

import com.justenoughoritech.accel.AcceleratorLayout;
import com.justenoughoritech.accel.AcceleratorParts;
import com.justenoughoritech.compat.jei.JEIPlugin;
import com.justenoughoritech.printer.BlueprintData;
import com.justenoughoritech.printer.BuildableLayout;
import com.justenoughoritech.printer.BuildInspection;
import com.justenoughoritech.printer.GhostOrientRequest;
import com.justenoughoritech.printer.PlacementStates;
import com.justenoughoritech.printer.PrinterContent;
import com.justenoughoritech.printer.PrinterControlRequest;
import com.justenoughoritech.printer.PrinterEntity;
import com.justenoughoritech.printer.PrinterLayout;
import com.justenoughoritech.printer.ReactorBlueprintItem;
import com.justenoughoritech.sim.ReactorLayout;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.rendertype.OutputTarget;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntPredicate;

import static com.justenoughoritech.client.SimulatorWidget.tr;

@EventBusSubscriber(modid = "just_enough_oritech", value = Dist.CLIENT)
public final class ProjectionController {
    private static RenderType projectionLines;
    private static final int GHOST_LIMIT = 4_096;
    private static final int OUTLINE_LIMIT = 12_000;
    private static final double ASSIST_RANGE = 10.0;

    private record GhostBlock(ReactorLayout.Placement placement, BlockState state, int alphaTint, double distSq) {}

    private static KeyMapping lockKey, cancelKey, rotateKey, openKey, sliceKey;
    private static boolean active, locked;
    private static boolean manualAcceleratorMode;
    private static BlockHitResult lockedHit;
    private static BlockPos lockedOrigin;
    private static BlueprintData activeBlueprint;
    private static Rotation rotation = Rotation.NONE;
    private static Rotation previewRotation;
    private static Mirror previewMirror;
    private static ClientLevel world;
    private static PrinterEntity printer;
    private static PrinterEntity aimTarget;
    private static BuildableLayout preview;
    private static BuildableLayout lastActiveLayout;
    private static List<ReactorLayout.Placement> placements = List.of();
    private static int revision = -1;
    private static boolean migratedKeys;
    private static BuildInspection manualInspection;
    private static boolean finishedInspection;
    private static long nextInspection;
    private static boolean sliceMode;
    private static int sliceY;
    private static int sliceRemaining = -1;
    private static boolean sliceAllowAutoAdvance;
    private static List<ReactorLayout.Placement> sliceCache = List.of();
    private static BuildableLayout sliceCacheLayout;
    private static int sliceCacheRevision = -1;
    private static int sliceCacheY = -1;
    private static Rotation sliceCacheRotation;
    private static Mirror sliceCacheMirror;
    private static PrinterLayout lastStatsLayout;
    private static int lastStatsRfPerPulse = -1;
    private static Component lastStatsComponent;

    // Ghost placement auto-orient tracking (only fires on transition empty -> newly placed matching block)
    private static final Set<BlockPos> observedPresentBlocks = new HashSet<>();
    private static BlockPos lastAssistAnchor;
    private static Rotation lastAssistRotation;
    private static BuildableLayout lastAssistLayout;
    private static int lastAssistRevision = -1;

    private ProjectionController() {}

    private static RenderType projectionLines() {
        if (projectionLines == null) {
            projectionLines = RenderType.create("just_enough_oritech_projection",
                    RenderSetup.builder(RenderPipelines.LINES_TRANSLUCENT)
                            .setOutputTarget(OutputTarget.MAIN_TARGET).createRenderSetup());
        }
        return projectionLines;
    }

    public static int clampSlice(int y, int maxLayer) {
        return maxLayer <= 0 ? 0 : Math.clamp(y, 0, maxLayer);
    }

    public static int nextIncompleteLayer(int currentY, int maxLayer, IntPredicate hasMissing) {
        if (maxLayer <= 0) return 0;
        int clamped = clampSlice(currentY, maxLayer);
        if (hasMissing == null || hasMissing.test(clamped)) return clamped;
        for (int y = clamped + 1; y <= maxLayer; y++) {
            if (hasMissing.test(y)) return y;
        }
        for (int y = 0; y < clamped; y++) {
            if (hasMissing.test(y)) return y;
        }
        return clamped;
    }

    public static void registerKeys(RegisterKeyMappingsEvent event) {
        var category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("just_enough_oritech", "main"));
        event.registerCategory(category);
        lockKey = register(event, "lock_projection", GLFW.GLFW_KEY_Y, category);
        cancelKey = register(event, "cancel_projection", GLFW.GLFW_KEY_N, category);
        rotateKey = register(event, "rotate_projection", GLFW.GLFW_KEY_R, category);
        openKey = register(event, "open_simulator", GLFW.GLFW_KEY_K, category);
        sliceKey = register(event, "projection_layer", GLFW.GLFW_KEY_V, category);
        ReactorBlueprintItem.clientUseHandler = ProjectionController::handleBlueprintUse;
        ReactorBlueprintItem.clientStatsSupplier = ProjectionController::blueprintStatsTooltip;
    }

    private static Component blueprintStatsTooltip(PrinterLayout layout) {
        if (layout == null) return null;
        if (layout.isAccelerator()) {
            var resolved = layout.resolveAcceleratorDraft();
            if (resolved == null) {
                return tr("blueprint_stats_blocks", ReactorBlueprintItem.Stats.totalBlocks(layout))
                        .copy().withStyle(ChatFormatting.GOLD);
            }
            return tr("accel.blueprint_stats",
                    resolved.count(AcceleratorParts.Kind.MOTOR),
                    resolved.count(AcceleratorParts.Kind.CONTROLLER),
                    resolved.totalBlocks()).copy().withStyle(ChatFormatting.GOLD);
        }
        int rfPerPulse = ClientRuntimeConfig.config().rfPerPulse();
        if (rfPerPulse == lastStatsRfPerPulse && layout.equals(lastStatsLayout) && lastStatsComponent != null) {
            return lastStatsComponent;
        }
        var resolved = layout.resolveDraft(PrinterLayout.LIMIT);
        Component result;
        if (resolved == null) {
            result = tr("blueprint_stats_blocks", ReactorBlueprintItem.Stats.totalBlocks(layout))
                    .copy().withStyle(ChatFormatting.GOLD);
        } else {
            long blocks = ReactorBlueprintItem.Stats.totalBlocks(resolved);
            long rawRf = ReactorBlueprintItem.Stats.estimatedRawRf(resolved, rfPerPulse);
            result = tr("blueprint_stats", blocks, rawRf).copy().withStyle(ChatFormatting.GOLD);
        }
        lastStatsLayout = layout;
        lastStatsRfPerPulse = rfPerPulse;
        lastStatsComponent = result;
        return result;
    }

    private static void handleBlueprintUse(ItemStack stack, boolean sneaking) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || stack == null) return;
        var data = stack.get(PrinterContent.BLUEPRINT_DATA.get());
        if (data == null) return;

        if (data.layout().isAccelerator()) {
            var resolved = data.layout().resolveAccelerator();
            if (resolved == null) resolved = data.layout().resolveAcceleratorDraft();
            if (resolved == null) {
                if (mc.gui != null) mc.gui.setOverlayMessage(tr("printer_invalid"), false);
                return;
            }
            if (sneaking) {
                AcceleratorWorkbench.INSTANCE.loadBlueprint(data.name(), resolved);
                JEIPlugin.openAcceleratorSimulator();
                return;
            }
            if (isPreviewingBlueprint(data)) {
                clear();
                return;
            }
            AcceleratorWorkbench.INSTANCE.loadBlueprint(data.name(), resolved);
            var anchorOpt = data.anchor();
            if (anchorOpt.isPresent() && anchorOpt.get().dimension().equals(mc.level.dimension().identifier())) {
                var anchor = anchorOpt.get();
                beginAnchored(anchor.origin(), anchor.rotation(), data, true);
            } else {
                begin(false, true);
                if (active) {
                    activeBlueprint = data;
                    if (anchorOpt.isPresent()) rotation = anchorOpt.get().rotation();
                }
            }
            return;
        }

        int limit = Math.min(PrinterLayout.LIMIT, ClientRuntimeConfig.config().maxSize());
        var resolved = data.layout().resolve(limit);
        if (resolved == null) resolved = data.layout().resolveDraft(limit);
        if (resolved == null) {
            if (mc.gui != null) mc.gui.setOverlayMessage(tr("printer_invalid"), false);
            return;
        }
        if (sneaking) {
            Workbench.INSTANCE.loadBlueprint(data.name(), resolved);
            JEIPlugin.openSimulator();
            return;
        }
        if (isPreviewingBlueprint(data)) {
            clear();
            return;
        }
        Workbench.INSTANCE.loadBlueprint(data.name(), resolved);
        var anchorOpt = data.anchor();
        if (anchorOpt.isPresent() && anchorOpt.get().dimension().equals(mc.level.dimension().identifier())) {
            var anchor = anchorOpt.get();
            beginAnchored(anchor.origin(), anchor.rotation(), data, false);
        } else {
            begin(false, false);
            if (active) {
                activeBlueprint = data;
                if (anchorOpt.isPresent()) rotation = anchorOpt.get().rotation();
            }
        }
    }

    private static boolean isPreviewingBlueprint(BlueprintData data) {
        return active && printer == null && aimTarget == null && data != null && data.equals(activeBlueprint);
    }

    public static void beginAnchored(BlockPos origin, Rotation rot, BlueprintData blueprint, boolean accelerator) {
        begin(false, accelerator);
        if (!active) return;
        locked = true;
        lockedHit = null;
        lockedOrigin = origin.immutable();
        rotation = rot == null ? Rotation.NONE : rot;
        activeBlueprint = blueprint;
        resetAssistTracking();
    }

    private static KeyMapping register(RegisterKeyMappingsEvent event, String name, int key, KeyMapping.Category category) {
        var mapping = new KeyMapping("key.just_enough_oritech." + name, InputConstants.Type.KEYSYM, key, category);
        event.register(mapping);
        return mapping;
    }

    public static void begin() {
        begin(true, false);
    }

    public static void beginAccelerator() {
        begin(true, true);
    }

    private static void begin(boolean closeScreen, boolean accelerator) {
        var client = Minecraft.getInstance();
        if (client.level == null) return;
        world = client.level;
        active = true;
        manualAcceleratorMode = accelerator;
        locked = false;
        lockedHit = null;
        lockedOrigin = null;
        activeBlueprint = null;
        rotation = Rotation.NONE;
        printer = null;
        aimTarget = null;
        preview = null;
        lastActiveLayout = null;
        previewMirror = null;
        manualInspection = null;
        resetSliceState();
        resetAssistTracking();
        drainKey(lockKey);
        drainKey(cancelKey);
        drainKey(rotateKey);
        drainKey(sliceKey);
        if (closeScreen) client.setScreen(null);
    }

    static void beginPrinterAim(PrinterEntity target) {
        if (target == null || target.layout() == null) return;
        begin(true, target.layout().isAccelerator());
        if (!active) return;
        aimTarget = target;
        rotation = target.rotation();
    }

    private static void drainKey(KeyMapping mapping) {
        if (mapping == null) return;
        while (mapping.consumeClick()) {}
    }

    static void previewPrinter(PrinterEntity source) {
        begin(false, source != null && source.layout() != null && source.layout().isAccelerator());
        if (!active) return;
        printer = source;
        locked = true;
        resetAssistTracking();
    }

    static boolean isPreviewingPrinter(PrinterEntity source) {
        return active && source != null && printer == source && aimTarget == null;
    }

    static void togglePrinterPreview(PrinterEntity source) {
        if (isPreviewingPrinter(source)) clear();
        else previewPrinter(source);
    }

    public static void offerPoweredPrinter(PrinterEntity source) {
        var mc = Minecraft.getInstance();
        if (active || mc.screen != null || mc.player == null || !source.getBlockPos().closerToCenterThan(mc.player.position(), 32))
            return;
        previewPrinter(source);
    }

    public static Optional<BlueprintData.Anchor> lockedAnchor() {
        return lockedAnchorFor(false);
    }

    public static Optional<BlueprintData.Anchor> lockedAnchorFor(boolean accelerator) {
        if (!active || !locked || printer != null || aimTarget != null || world == null
                || manualAcceleratorMode != accelerator) {
            return Optional.empty();
        }
        BuildableLayout layout = accelerator ? AcceleratorWorkbench.INSTANCE.layout : Workbench.INSTANCE.layout;
        BlockPos origin;
        if (lockedOrigin != null) {
            origin = lockedOrigin;
        } else if (lockedHit != null) {
            origin = layout.buildOrigin(
                    lockedHit.getBlockPos().relative(lockedHit.getDirection()),
                    lockedHit.getDirection(),
                    rotation);
        } else {
            return Optional.empty();
        }
        return Optional.of(new BlueprintData.Anchor(world.dimension().identifier(), origin, rotation));
    }

    public static void clearLockedAnchor() {
        if (printer == null && aimTarget == null) clear();
    }

    private static BlockHitResult aimedFace() {
        var target = Minecraft.getInstance().hitResult;
        return target instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK ? hit : null;
    }

    private static BlockPos manualOrigin(BuildableLayout layout) {
        if (locked && lockedOrigin != null) return lockedOrigin;
        var hit = locked ? lockedHit : aimedFace();
        return hit == null ? null : layout.buildOrigin(hit.getBlockPos().relative(hit.getDirection()), hit.getDirection(), rotation);
    }

    public static boolean handleProjectionKey(KeyEvent key, int action) {
        var mc = Minecraft.getInstance();
        if (!active || mc.level != world || mc.screen != null || lockKey == null || cancelKey == null) return false;
        boolean confirm = printer == null && lockKey.matches(key);
        boolean cancel = cancelKey.matches(key);
        boolean rotate = printer == null && !locked && rotateKey != null && rotateKey.matches(key);
        boolean toggleSlice = sliceKey != null && sliceKey.matches(key);
        boolean stepDown = !toggleSlice && sliceMode && key.key() == GLFW.GLFW_KEY_LEFT_BRACKET;
        boolean stepUp = !toggleSlice && sliceMode && key.key() == GLFW.GLFW_KEY_RIGHT_BRACKET;
        if (!confirm && !cancel && !rotate && !toggleSlice && !stepDown && !stepUp) return false;
        if (action == GLFW.GLFW_PRESS) {
            if (cancel) clear();
            else if (confirm) lock();
            else if (rotate) rotate();
            else if (toggleSlice) toggleSlice();
            else if (stepDown) stepSlice(-1);
            else stepSlice(1);
        } else if (action == GLFW.GLFW_REPEAT && (stepDown || stepUp)) {
            stepSlice(stepDown ? -1 : 1);
        }
        return action != GLFW.GLFW_RELEASE;
    }

    @SubscribeEvent
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        var mc = Minecraft.getInstance();
        if (!active || !sliceMode || mc.level != world || mc.screen != null || !mc.hasAltDown()) return;
        double dy = event.getScrollDeltaY();
        if (dy == 0.0) return;
        stepSlice(dy > 0 ? 1 : -1);
        event.setCanceled(true);
    }

    private static void lock() {
        var hit = aimedFace();
        if (hit == null) return;
        if (aimTarget != null) {
            var layout = aimTarget.layout();
            if (layout != null) {
                var newOrigin = layout.buildOrigin(hit.getBlockPos().relative(hit.getDirection()), hit.getDirection(), rotation);
                var target = aimTarget;
                ClientPacketDistributor.sendToServer(PrinterControlRequest.setAnchor(target.getBlockPos(), newOrigin, rotation));
                previewPrinter(target);
            }
            return;
        }
        lockedOrigin = null;
        lockedHit = hit;
        locked = true;
        resetAssistTracking();
    }

    private static void rotate() {
        rotation = rotation.getRotated(Rotation.CLOCKWISE_90);
        resetAssistTracking();
    }

    private static void resetAssistTracking() {
        observedPresentBlocks.clear();
        lastAssistAnchor = null;
        lastAssistRotation = null;
        lastAssistLayout = null;
        lastAssistRevision = -1;
    }

    private static void resetSliceState() {
        sliceMode = false;
        sliceY = 0;
        sliceRemaining = -1;
        sliceAllowAutoAdvance = false;
        invalidateSliceCache();
    }

    private static void invalidateSliceCache() {
        sliceCache = List.of();
        sliceCacheLayout = null;
        sliceCacheRevision = -1;
        sliceCacheY = -1;
        sliceCacheRotation = null;
        sliceCacheMirror = null;
    }

    private static void toggleSlice() {
        var selected = activeLayout();
        if (selected == null || selected.outerHeight() <= 1) return;
        if (sliceMode) {
            resetSliceState();
            return;
        }
        if (printer == null) refreshManualPlacements();
        sliceMode = true;
        int maxLayer = selected.outerHeight() - 1;
        var anchor = activeAnchor(selected);
        var rot = activeRotation();
        var mir = activeMirror();
        var blocks = activeBlocks();
        if (anchor != null && world != null) {
            var blockCache = new HashMap<String, Block>();
            sliceY = nextIncompleteLayer(0, maxLayer,
                    y -> hasMissingOnLayer(world, anchor, selected, blocks, y, rot, mir, blockCache));
            sliceRemaining = countMissingOnLayer(world, anchor, selected, blocks, sliceY, rot, mir, blockCache);
            sliceAllowAutoAdvance = sliceRemaining > 0;
        } else {
            sliceY = 0;
            sliceRemaining = slicePlacementsFor(selected, blocks, 0, rot, mir).size();
            sliceAllowAutoAdvance = true;
        }
    }

    private static void stepSlice(int delta) {
        var selected = activeLayout();
        if (!sliceMode || selected == null) return;
        int maxLayer = selected.outerHeight() - 1;
        int next = clampSlice(sliceY + delta, maxLayer);
        if (next == sliceY) return;
        sliceY = next;
        sliceAllowAutoAdvance = false;
        var anchor = activeAnchor(selected);
        var rot = activeRotation();
        var mir = activeMirror();
        var blocks = activeBlocks();
        if (anchor != null && world != null) {
            sliceRemaining = countMissingOnLayer(world, anchor, selected, blocks, sliceY, rot, mir, new HashMap<>());
            if (sliceRemaining > 0) sliceAllowAutoAdvance = true;
        } else {
            sliceRemaining = slicePlacementsFor(selected, blocks, sliceY, rot, mir).size();
        }
    }

    public static void clear() {
        active = locked = false;
        manualAcceleratorMode = false;
        lockedHit = null;
        lockedOrigin = null;
        activeBlueprint = null;
        printer = null;
        aimTarget = null;
        preview = null;
        lastActiveLayout = null;
        placements = List.of();
        previewRotation = null;
        previewMirror = null;
        revision = -1;
        manualInspection = null;
        finishedInspection = false;
        nextInspection = 0;
        resetSliceState();
        resetAssistTracking();
    }

    /** Drop every preview derived from the previous server session, e.g. on disconnect. */
    static void onDisconnect() {
        clear();
        world = null;
        rotation = Rotation.NONE;
        lastStatsLayout = null;
        lastStatsRfPerPulse = -1;
        lastStatsComponent = null;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        if (!migratedKeys && lockKey != null && cancelKey != null && openKey != null) {
            migratedKeys = true;
            boolean lockChanged = migrateKey(lockKey, GLFW.GLFW_KEY_L);
            boolean cancelChanged = migrateKey(cancelKey, GLFW.GLFW_KEY_K);
            boolean openChanged = migrateKey(openKey, GLFW.GLFW_KEY_J);
            if (lockChanged || cancelChanged || openChanged) {
                KeyMapping.resetMapping();
                client.options.save();
            }
        }
        if (openKey != null && openKey.consumeClick() && client.level != null) {
            if (active && manualAcceleratorMode) JEIPlugin.openAcceleratorSimulator();
            else JEIPlugin.openSimulator();
        }
        boolean requestedRotation = rotateKey != null && rotateKey.consumeClick();
        if (!active) return;
        if (client.level != world
                || (printer != null && (printer.isRemoved() || printer.layout() == null))
                || (aimTarget != null && (aimTarget.isRemoved() || aimTarget.layout() == null))) {
            clear();
            return;
        }
        if (cancelKey != null && cancelKey.consumeClick()) clear();
        if (active && printer == null && lockKey != null && lockKey.consumeClick()) lock();
        if (active && printer == null && !locked && client.screen == null && requestedRotation) rotate();
        if (active && client.screen == null && sliceKey != null && sliceKey.consumeClick()) toggleSlice();
        if (active && printer == null) inspectManual(client.level);

        var selected = active ? activeLayout() : null;
        if (active && selected != null) {
            if (lastActiveLayout != null && selected != lastActiveLayout) {
                resetSliceState();
                resetAssistTracking();
            }
            lastActiveLayout = selected;
            var anchor = activeAnchor(selected);
            if (sliceMode) syncSlice(client.level, selected, anchor);
            if ((locked || printer != null) && anchor != null && client.player != null) {
                checkGhostPlacementAssist(client.level, client.player, selected, anchor, activeRotation(), activeBlocks());
            }
        }

        if (active && client.screen == null && client.gui != null && lockKey != null && cancelKey != null && rotateKey != null) {
            if (sliceMode && selected != null && sliceKey != null) {
                client.gui.setOverlayMessage(tr("projection_slice_hud",
                        sliceY + 1, selected.outerHeight(), Math.max(0, sliceRemaining),
                        sliceKey.getTranslatedKeyMessage(), cancelKey.getTranslatedKeyMessage()), false);
            } else if (!locked) {
                var msg = tr("aim", rotateKey.getTranslatedKeyMessage(),
                        lockKey.getTranslatedKeyMessage(), cancelKey.getTranslatedKeyMessage());
                if (sliceKey != null && selected != null && selected.outerHeight() > 1) {
                    msg = msg.copy().append(Component.literal(" | "))
                            .append(tr("projection_slice_hint", sliceKey.getTranslatedKeyMessage()));
                }
                client.gui.setOverlayMessage(msg, false);
            } else if (printer == null && openKey != null) {
                var msg = tr(selected != null && selected.isAccelerator() ? "accel.aim_locked_assist" : "aim_locked",
                        openKey.getTranslatedKeyMessage(), cancelKey.getTranslatedKeyMessage());
                if (sliceKey != null && selected != null && selected.outerHeight() > 1) {
                    msg = msg.copy().append(Component.literal(" | "))
                            .append(tr("projection_slice_hint", sliceKey.getTranslatedKeyMessage()));
                }
                client.gui.setOverlayMessage(msg, false);
            }
        }
    }

    /**
     * Detects newly placed matching blocks inside active ghost cells within player reach and sends
     * {@link GhostOrientRequest} once per placement transition so angles/bends are auto-applied.
     */
    public static int checkGhostPlacementAssist(ClientLevel level, Player player, BuildableLayout selected,
                                                BlockPos anchor, Rotation rot, List<ReactorLayout.Placement> blocks) {
        if (level == null || player == null || selected == null || anchor == null || blocks == null || blocks.isEmpty()) {
            return 0;
        }
        int curRev = printer != null ? 0 : revision;
        boolean initialSeed = !anchor.equals(lastAssistAnchor)
                || rot != lastAssistRotation
                || selected != lastAssistLayout
                || curRev != lastAssistRevision;
        if (initialSeed) {
            observedPresentBlocks.clear();
            lastAssistAnchor = anchor.immutable();
            lastAssistRotation = rot;
            lastAssistLayout = selected;
            lastAssistRevision = curRev;
        }

        int sent = 0;
        var blockCache = new HashMap<String, Block>();
        double rangeSq = ASSIST_RANGE * ASSIST_RANGE;
        double px = player.getX(), py = player.getY(), pz = player.getZ();

        for (var plan : blocks) {
            if (plan.properties().isEmpty() && !selected.isAccelerator()) continue;
            if (!PlacementStates.isOrientableBlock(plan.blockId())) continue;
            int wx = anchor.getX() + plan.x();
            int wy = anchor.getY() + plan.y();
            int wz = anchor.getZ() + plan.z();
            double dx = (wx + 0.5) - px, dy = (wy + 0.5) - py, dz = (wz + 0.5) - pz;
            if (!initialSeed && dx * dx + dy * dy + dz * dz > rangeSq) continue;

            BlockPos worldPos = new BlockPos(wx, wy, wz);
            if (!level.hasChunkAt(worldPos)) continue;

            Block expected = blockCache.computeIfAbsent(plan.blockId(), id -> {
                Identifier parsed = Identifier.tryParse(id);
                return parsed == null || !BuiltInRegistries.BLOCK.containsKey(parsed)
                        ? null : BuiltInRegistries.BLOCK.getValue(parsed);
            });
            if (expected == null) continue;

            BlockState current = level.getBlockState(worldPos);
            if (!current.is(expected)) {
                observedPresentBlocks.remove(worldPos);
                continue;
            }
            if (initialSeed) {
                observedPresentBlocks.add(worldPos);
                continue;
            }
            if (observedPresentBlocks.add(worldPos)) {
                Map<String, String> targetProps = plan.properties();
                if (!targetProps.isEmpty() && !PlacementStates.matchesWorldState(current, expected, plan)) {
                    ClientPacketDistributor.sendToServer(new GhostOrientRequest(worldPos, plan.blockId(), targetProps));
                    sent++;
                }
            }
        }
        return sent;
    }

    private static BuildableLayout activeLayout() {
        return printer != null ? printer.layout() : manualLayout();
    }

    private static BlockPos activeAnchor(BuildableLayout selected) {
        return printer != null ? printer.anchor() : manualOrigin(selected);
    }

    private static Rotation activeRotation() {
        return printer != null ? printer.rotation() : rotation;
    }

    private static Mirror activeMirror() {
        return printer != null ? printer.mirror() : manualMirror();
    }

    private static List<ReactorLayout.Placement> activeBlocks() {
        return printer != null ? printer.placements() : placements;
    }

    private static BuildableLayout manualLayout() {
        if (aimTarget != null) return aimTarget.layout();
        return manualAcceleratorMode ? AcceleratorWorkbench.INSTANCE.layout : Workbench.INSTANCE.layout;
    }

    private static Mirror manualMirror() {
        return aimTarget != null ? aimTarget.mirror() : Mirror.NONE;
    }

    private static void inspectManual(ClientLevel level) {
        var layout = manualLayout();
        if (layout == null) {
            manualInspection = null;
            return;
        }
        refreshManualPlacements();
        var origin = manualOrigin(layout);
        if (origin == null) {
            manualInspection = null;
            return;
        }
        if (manualInspection == null || !origin.equals(manualInspection.origin())
                || (finishedInspection && level.getGameTime() >= nextInspection)) {
            manualInspection = new BuildInspection(placements, origin, 0);
            finishedInspection = false;
        }
        if (!finishedInspection && manualInspection.scan(level, 2048, true)) {
            finishedInspection = true;
            nextInspection = level.getGameTime() + 10;
        }
    }

    private static void refreshManualPlacements() {
        var layout = manualLayout();
        var mirror = manualMirror();
        int rev = aimTarget != null ? 0
                : (manualAcceleratorMode ? AcceleratorWorkbench.INSTANCE.revision() : Workbench.INSTANCE.revision());
        if (preview == layout && revision == rev && previewRotation == rotation && previewMirror == mirror) return;
        boolean layoutChanged = preview != null && (preview != layout || revision != rev);
        preview = layout;
        revision = rev;
        previewRotation = rotation;
        previewMirror = mirror;
        if (layoutChanged) {
            activeBlueprint = null;
            resetSliceState();
            resetAssistTracking();
        } else {
            invalidateSliceCache();
        }
        if (layout == null) {
            placements = List.of();
        } else {
            long outerVol = (long) layout.outerWidth(rotation) * layout.outerHeight() * layout.outerLength(rotation);
            placements = outerVol > OUTLINE_LIMIT ? List.of() : layout.placements(rotation, mirror);
        }
        manualInspection = null;
    }

    private static List<ReactorLayout.Placement> slicePlacementsFor(BuildableLayout selected,
                                                                    List<ReactorLayout.Placement> blocks,
                                                                    int targetY, Rotation rot, Mirror mir) {
        int rev = printer != null ? 0 : revision;
        if (sliceCacheLayout == selected && sliceCacheRevision == rev && sliceCacheY == targetY
                && sliceCacheRotation == rot && sliceCacheMirror == mir) {
            return sliceCache;
        }
        List<ReactorLayout.Placement> result;
        if (!blocks.isEmpty() && blocks.size() <= OUTLINE_LIMIT) {
            var filtered = new ArrayList<ReactorLayout.Placement>();
            for (var block : blocks) {
                if (block.y() == targetY) filtered.add(block);
            }
            result = List.copyOf(filtered);
        } else {
            long layerArea = (long) selected.outerWidth(rot) * selected.outerLength(rot);
            result = layerArea > OUTLINE_LIMIT ? List.of() : selected.layerPlacements(targetY, rot, mir);
        }
        sliceCacheLayout = selected;
        sliceCacheRevision = rev;
        sliceCacheY = targetY;
        sliceCacheRotation = rot;
        sliceCacheMirror = mir;
        sliceCache = result;
        return result;
    }

    private static boolean isMissingAt(ClientLevel level, BlockPos anchor, ReactorLayout.Placement block,
                                       BlockPos.MutableBlockPos cursor, Map<String, Block> blockCache) {
        cursor.set(anchor.getX() + block.x(), anchor.getY() + block.y(), anchor.getZ() + block.z());
        var expected = blockCache.computeIfAbsent(block.blockId(), id -> {
            var parsed = Identifier.tryParse(id);
            return parsed == null ? null : BuiltInRegistries.BLOCK.getValue(parsed);
        });
        if (expected == null) return false;
        if (!level.hasChunkAt(cursor)) return true;
        return !PlacementStates.matchesWorldState(level.getBlockState(cursor), expected, block);
    }

    private static boolean hasMissingOnLayer(ClientLevel level, BlockPos anchor, BuildableLayout selected,
                                             List<ReactorLayout.Placement> blocks, int targetY,
                                             Rotation rot, Mirror mir, Map<String, Block> blockCache) {
        var cursor = new BlockPos.MutableBlockPos();
        if (!blocks.isEmpty() && blocks.size() <= OUTLINE_LIMIT) {
            for (var block : blocks) {
                if (block.y() == targetY && isMissingAt(level, anchor, block, cursor, blockCache)) return true;
            }
            return false;
        }
        long layerArea = (long) selected.outerWidth(rot) * selected.outerLength(rot);
        if (layerArea > OUTLINE_LIMIT) return false;
        for (var block : selected.layerPlacements(targetY, rot, mir)) {
            if (isMissingAt(level, anchor, block, cursor, blockCache)) return true;
        }
        return false;
    }

    private static int countMissingOnLayer(ClientLevel level, BlockPos anchor, BuildableLayout selected,
                                           List<ReactorLayout.Placement> blocks, int targetY,
                                           Rotation rot, Mirror mir, Map<String, Block> blockCache) {
        var cursor = new BlockPos.MutableBlockPos();
        int missing = 0;
        for (var block : slicePlacementsFor(selected, blocks, targetY, rot, mir)) {
            if (isMissingAt(level, anchor, block, cursor, blockCache)) missing++;
        }
        return missing;
    }

    private static void syncSlice(ClientLevel level, BuildableLayout selected, BlockPos anchor) {
        int maxLayer = selected.outerHeight() - 1;
        sliceY = clampSlice(sliceY, maxLayer);
        var rot = activeRotation();
        var mir = activeMirror();
        var blocks = activeBlocks();
        if (anchor == null) {
            sliceRemaining = slicePlacementsFor(selected, blocks, sliceY, rot, mir).size();
            return;
        }
        var blockCache = new HashMap<String, Block>();
        int missing = countMissingOnLayer(level, anchor, selected, blocks, sliceY, rot, mir, blockCache);
        if (missing > 0) {
            sliceAllowAutoAdvance = true;
            sliceRemaining = missing;
            return;
        }
        if (sliceAllowAutoAdvance) {
            int next = nextIncompleteLayer(sliceY, maxLayer,
                    y -> hasMissingOnLayer(level, anchor, selected, blocks, y, rot, mir, blockCache));
            if (next != sliceY) {
                sliceY = next;
                missing = countMissingOnLayer(level, anchor, selected, blocks, sliceY, rot, mir, blockCache);
                sliceAllowAutoAdvance = missing > 0;
            } else {
                sliceAllowAutoAdvance = false;
            }
        }
        sliceRemaining = missing;
    }

    private static boolean migrateKey(KeyMapping mapping, int oldDefault) {
        if (!mapping.getKey().equals(InputConstants.Type.KEYSYM.getOrCreate(oldDefault))) return false;
        mapping.setKey(mapping.getDefaultKey());
        return true;
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent.AfterLevel event) {
        if (!active || world == null || Minecraft.getInstance().level != world) return;
        var selected = activeLayout();
        if (selected == null) return;
        if (lastActiveLayout != null && selected != lastActiveLayout) {
            resetSliceState();
            resetAssistTracking();
        }
        lastActiveLayout = selected;
        var anchor = activeAnchor(selected);
        if (anchor == null) return;
        if (printer == null) refreshManualPlacements();
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera().position();
        var pose = event.getPoseStack();
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        var selectedRotation = activeRotation();
        var selectedMirror = activeMirror();
        var blocks = activeBlocks();
        int buildWidth = selected.buildWidth(selectedRotation);
        int outerW = selected.outerWidth(selectedRotation);
        int outerH = selected.outerHeight();
        int outerL = selected.outerLength(selectedRotation);
        boolean slicing = sliceMode && outerH > 1;
        int targetSliceY = slicing ? clampSlice(sliceY, outerH - 1) : -1;
        if (slicing) sliceY = targetSliceY;
        var renderBlocks = slicing
                ? slicePlacementsFor(selected, blocks, targetSliceY, selectedRotation, selectedMirror)
                : blocks;
        long outerVol = (long) outerW * outerH * outerL;
        long layerArea = (long) outerW * outerL;
        boolean tooBigForBlocks = slicing
                ? (layerArea > OUTLINE_LIMIT || renderBlocks.size() > OUTLINE_LIMIT)
                : (outerVol > OUTLINE_LIMIT || blocks.size() > OUTLINE_LIMIT);
        var obstructions = new ArrayList<BlockPos>();
        var ghosts = new ArrayList<GhostBlock>();

        if (!tooBigForBlocks && !renderBlocks.isEmpty() && renderBlocks.size() <= GHOST_LIMIT) {
            var cursor = new BlockPos.MutableBlockPos();
            var blockCache = new HashMap<String, Block>();
            for (var block : renderBlocks) {
                cursor.set(anchor.getX() + block.x(), anchor.getY() + block.y(), anchor.getZ() + block.z());
                if (!world.hasChunkAt(cursor)) continue;
                var expected = blockCache.computeIfAbsent(block.blockId(), id -> {
                    var parsed = Identifier.tryParse(id);
                    return parsed == null ? null : BuiltInRegistries.BLOCK.getValue(parsed);
                });
                if (expected == null) continue;
                var current = world.getBlockState(cursor);
                if (PlacementStates.matchesWorldState(current, expected, block)) continue;
                if (!current.isAir() && !current.canBeReplaced() && !current.is(expected)) {
                    obstructions.add(cursor.immutable());
                }
                var modelState = PlacementStates.resolveState(expected, block, buildWidth, !selected.isAccelerator());
                int alphaTint = ReactorLayout.WALL.equals(block.blockId()) ? 0x4CFFFFFF
                        : (ReactorLayout.CONTROLLER.equals(block.blockId())
                        || ReactorLayout.ENERGY_PORT.equals(block.blockId())
                        || ReactorLayout.FUEL_PORT.equals(block.blockId())
                        || ReactorLayout.COOLANT_PORT.equals(block.blockId())
                        || AcceleratorParts.CONTROLLER_BLOCK.equals(block.blockId())) ? 0xB8FFFFFF : 0xB0FFFFFF;
                double dx = (cursor.getX() + 0.5) - camera.x;
                double dy = (cursor.getY() + 0.5) - camera.y;
                double dz = (cursor.getZ() + 0.5) - camera.z;
                ghosts.add(new GhostBlock(block, modelState, alphaTint, dx * dx + dy * dy + dz * dz));
            }
            ghosts.sort(Comparator.comparingDouble(GhostBlock::distSq).reversed());
        }

        pose.pushPose();
        try {
            pose.mulPose(event.getModelViewMatrix());
            pose.translate(anchor.getX() - camera.x, anchor.getY() - camera.y, anchor.getZ() - camera.z);
            if (!ghosts.isEmpty()) {
                drawGhostBlocks(buffers, pose, ghosts);
            }
            var linesType = projectionLines();
            var out = buffers.getBuffer(linesType);
            if (tooBigForBlocks) {
                box(out, pose.last(), 0, 0, 0, outerW, outerH, outerL, 0x9099DDF8);
                if (!selected.isAccelerator() && (!slicing || targetSliceY == 1)) {
                    for (var b : selected.layerPlacements(1, selectedRotation, selectedMirror)) {
                        if (ReactorLayout.CONTROLLER.equals(b.blockId())) {
                            box(out, pose.last(), b.x(), b.y(), b.z(), b.x() + 1f, b.y() + 1f, b.z() + 1f, 0xFFFFD258, 2.5f);
                            break;
                        }
                    }
                }
            } else if (renderBlocks.size() > GHOST_LIMIT) {
                drawBlocks(out, pose, renderBlocks);
            } else if (ghosts.isEmpty()) {
                box(out, pose.last(), 0, 0, 0, outerW, outerH, outerL,
                        slicing ? 0x3099DDF8 : 0x9057E09B, slicing ? 1f : 1.5f);
            } else {
                box(out, pose.last(), -0.01f, -0.01f, -0.01f, outerW + 0.01f, outerH + 0.01f,
                        outerL + 0.01f, slicing ? 0x3099DDF8 : 0x4599DDF8, 1f);
                for (var g : ghosts) {
                    if (ReactorLayout.CONTROLLER.equals(g.placement().blockId())
                            || AcceleratorParts.CONTROLLER_BLOCK.equals(g.placement().blockId())) {
                        var b = g.placement();
                        box(out, pose.last(), b.x() - 0.01f, b.y() - 0.01f, b.z() - 0.01f,
                                b.x() + 1.01f, b.y() + 1.01f, b.z() + 1.01f, 0xD0FFD258, 2f);
                    }
                }
            }
            if (slicing) {
                int frameColor = (!tooBigForBlocks && renderBlocks.size() <= GHOST_LIMIT && ghosts.isEmpty())
                        ? 0xC057E09B : 0xD05CE1E6;
                box(out, pose.last(), -0.02f, targetSliceY - 0.01f, -0.02f,
                        outerW + 0.02f, targetSliceY + 1.01f, outerL + 0.02f, frameColor, 2f);
            }
            var manualObs = printer != null
                    ? (printer.report() == null ? null : printer.report().obstruction())
                    : (manualInspection == null || !anchor.equals(manualInspection.origin()) ? null : manualInspection.obstruction());
            if (!obstructions.isEmpty()) {
                for (var obs : obstructions) drawObstruction(out, pose, anchor, obs);
            } else if (manualObs != null && (!slicing || manualObs.getY() - anchor.getY() == targetSliceY)) {
                drawObstruction(out, pose, anchor, manualObs);
            }
            buffers.endBatch(linesType);
        } finally {
            pose.popPose();
        }
    }

    private static void drawGhostBlocks(net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers,
                                        PoseStack pose, List<GhostBlock> ghosts) {
        var models = Minecraft.getInstance().getModelManager().getBlockStateModelSet();
        var modelCache = new HashMap<BlockState, List<BlockStateModelPart>>();
        var ghostType = RenderTypes.entityTranslucent(TextureAtlas.LOCATION_BLOCKS);
        var output = buffers.getBuffer(ghostType);
        var quadInstance = new QuadInstance();
        quadInstance.setLightCoords(LightCoordsUtil.FULL_BRIGHT);
        quadInstance.setOverlayCoords(OverlayTexture.NO_OVERLAY);
        for (var entry : ghosts) {
            var b = entry.placement();
            var parts = modelCache.computeIfAbsent(entry.state(), s -> {
                var baked = new ArrayList<BlockStateModelPart>();
                models.get(s).collectParts(RandomSource.create(42), baked);
                return List.copyOf(baked);
            });
            pose.pushPose();
            pose.translate(b.x() + 0.002f, b.y() + 0.002f, b.z() + 0.002f);
            pose.scale(0.996f, 0.996f, 0.996f);
            for (var part : parts) {
                quadInstance.setColor(entry.alphaTint());
                for (var quad : part.getQuads(null)) output.putBakedQuad(pose.last(), quad, quadInstance);
                for (var face : Direction.values()) {
                    quadInstance.setColor(switch (face) {
                        case UP -> 0xFFFFFFFF;
                        case DOWN -> 0xFF999999;
                        case EAST, WEST -> 0xFFC8C8C8;
                        case NORTH, SOUTH -> 0xFFE2E2E2;
                    });
                    quadInstance.multiplyColor(entry.alphaTint());
                    for (var quad : part.getQuads(face)) output.putBakedQuad(pose.last(), quad, quadInstance);
                }
            }
            pose.popPose();
        }
        buffers.endBatch(ghostType);
    }

    private static void drawBlocks(VertexConsumer out, PoseStack pose, List<ReactorLayout.Placement> blocks) {
        for (var block : blocks) {
            int color = switch (block.blockId()) {
                case ReactorLayout.WALL -> 0x558ABAD8;
                case ReactorLayout.CONTROLLER, AcceleratorParts.CONTROLLER_BLOCK -> 0xD0FFD258;
                case ReactorLayout.ENERGY_PORT, AcceleratorParts.RING_BLOCK -> 0xD04FBAFF;
                case ReactorLayout.FUEL_PORT -> 0xD0FF9D58;
                case ReactorLayout.COOLANT_PORT, AcceleratorParts.MOTOR_BLOCK -> 0xD057D488;
                case AcceleratorParts.SENSOR_BLOCK -> 0xD08C7AFF;
                case AcceleratorParts.COLLECTOR_BLOCK -> 0xD0D95BFF;
                default -> 0xA0DEE9F0;
            };
            box(out, pose.last(), block.x() + .02f, block.y() + .02f, block.z() + .02f,
                    block.x() + .98f, block.y() + .98f, block.z() + .98f, color);
        }
    }

    private static void drawObstruction(VertexConsumer out, PoseStack pose, BlockPos origin, BlockPos obstruction) {
        int x = obstruction.getX() - origin.getX(), y = obstruction.getY() - origin.getY(), z = obstruction.getZ() - origin.getZ();
        box(out, pose.last(), x - .05f, y - .05f, z - .05f, x + 1.05f, y + 1.05f, z + 1.05f, 0xFFFF414A, 3f);
    }

    private static void box(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z, float xx, float yy, float zz, int color) {
        box(out, pose, x, y, z, xx, yy, zz, color, 1f);
    }

    private static void box(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z, float xx, float yy, float zz, int color, float width) {
        for (float a : new float[]{y, yy}) for (float b : new float[]{z, zz})
            line(out, pose, x, a, b, xx, a, b, 1, 0, 0, color, width);
        for (float a : new float[]{x, xx}) for (float b : new float[]{z, zz})
            line(out, pose, a, y, b, a, yy, b, 0, 1, 0, color, width);
        for (float a : new float[]{x, xx}) for (float b : new float[]{y, yy})
            line(out, pose, a, b, z, a, b, zz, 0, 0, 1, color, width);
    }

    private static void line(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z, float xx, float yy, float zz,
                             float nx, float ny, float nz, int color, float width) {
        out.addVertex(pose, x, y, z).setColor(color).setNormal(pose, nx, ny, nz).setLineWidth(width);
        out.addVertex(pose, xx, yy, zz).setColor(color).setNormal(pose, nx, ny, nz).setLineWidth(width);
    }
}
