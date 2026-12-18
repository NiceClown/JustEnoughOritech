package com.justenoughoritech.client;

import com.justenoughoritech.accel.AcceleratorConfig;
import com.justenoughoritech.accel.AcceleratorDesigner;
import com.justenoughoritech.accel.AcceleratorParts;
import com.justenoughoritech.accel.AcceleratorRedstoneGuide;
import com.justenoughoritech.accel.AcceleratorSimulation;
import com.justenoughoritech.network.ReactorConfigPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.justenoughoritech.client.SimulatorWidget.tr;

/**
 * Interactive Redstone & Wiring Setup Assistant for the Particle Accelerator Simulator.
 * Supports two persistent view modes:
 * <ul>
 *   <li>{@link ViewMode#DETAILED} ({@code 412x238}): beginner-friendly scrollable step cards with real item icons,
 *       switchable Dust vs Block/Lectern filter tabs, and the full 15-level Speed Sensor table.</li>
 *   <li>{@link ViewMode#COMPACT} ({@code 368x154}): small non-scrolling cheat-sheet modal with the 4-node schematic
 *       banner and concise 5-line overview.</li>
 * </ul>
 */
public final class AcceleratorRedstoneScreen extends Screen {
    public enum ViewMode {
        DETAILED,
        COMPACT
    }

    public enum CalibrationMethod {
        SIMPLE_DUST,
        COMPACT
    }

    static final int PANEL_W_DETAILED = 412, PANEL_H_DETAILED = 238;
    static final int PANEL_W_COMPACT = 368, PANEL_H_COMPACT = 176, PANEL_H_COMPACT_NO_TABS = 162;

    private static final AcceleratorWorkbench WB = AcceleratorWorkbench.INSTANCE;
    private static final int LEFT_COL_X_OFF = 8;
    private static final int LEFT_COL_W = 256;
    private static final int RIGHT_COL_X_OFF = 268;
    private static final int RIGHT_COL_W = 136;
    private static final int BODY_TOP_OFF = 54;
    private static final int BODY_H = 155;
    private static final int TAB_H = 14;
    private static final int TAB_GAP = 2;
    private static final int LINE_H = 10;

    private record CardParagraph(Component text, int color) {}

    private record GuideCard(int accent, List<ItemStack> icons, Component title, List<CardParagraph> paragraphs) {}

    private record CompactRow(ItemStack icon, Component text, int color) {}

    private final Screen parent;
    private final TextViewport text = new TextViewport();
    private final AcceleratorRedstoneGuide.Guide guide;

    private ViewMode viewMode;
    private CalibrationMethod method;
    private int panelW, panelH, left, top;
    private int scrollPx;
    private int lastContentH;
    private boolean draggingScrollbar;

    private OritechButton simpleTabBtn;
    private OritechButton compactTabBtn;
    private List<GuideCard> cachedCards = List.of();
    private List<CompactRow> cachedCompactRows = List.of();
    private CalibrationMethod cachedContentMethod;

    public AcceleratorRedstoneScreen(Screen parent) {
        super(tr("accel.rs.title"));
        this.parent = parent;
        this.viewMode = ClientPreferences.INSTANCE.redstoneViewMode();
        this.method = ClientPreferences.INSTANCE.redstoneFilterMethod();
        this.guide = AcceleratorRedstoneGuide.analyze(
                WB.layout,
                WB.simulation,
                WB.injectionMode,
                WB.effectiveTargetSpeed(),
                WB.goalMode.isCollisionGoal(),
                ClientRuntimeConfig.acceleratorConfig());
    }

    public ViewMode viewMode() { return viewMode; }

    public CalibrationMethod calibrationMethod() { return method; }

    static int panelWidthFor(ViewMode mode) {
        return mode == ViewMode.COMPACT ? PANEL_W_COMPACT : PANEL_W_DETAILED;
    }

    static int panelHeightFor(ViewMode mode) {
        return panelHeightFor(mode, true);
    }

    static int panelHeightFor(ViewMode mode, boolean hasMethodTabs) {
        if (mode == ViewMode.COMPACT) {
            return hasMethodTabs ? PANEL_H_COMPACT : PANEL_H_COMPACT_NO_TABS;
        }
        return PANEL_H_DETAILED;
    }

    static boolean shouldShowMethodTabs(AcceleratorRedstoneGuide.Guide guide) {
        return guide != null && guide.usesSpeedTrigger() && guide.triggerComparatorLevel() > 1;
    }

    private boolean showMethodTabs() {
        return shouldShowMethodTabs(guide);
    }

    private int cardsViewportX() { return left + LEFT_COL_X_OFF; }

    private int cardsViewportY() { return top + BODY_TOP_OFF + (showMethodTabs() ? TAB_H + TAB_GAP : 0); }

    private int cardsViewportW() { return LEFT_COL_W; }

    private int cardsViewportH() { return BODY_H - (showMethodTabs() ? TAB_H + TAB_GAP : 0); }

    @Override
    protected void init() {
        super.init();
        boolean hasTabs = showMethodTabs();
        panelW = panelWidthFor(viewMode);
        panelH = panelHeightFor(viewMode, hasTabs);
        left = (width - panelW) / 2;
        top = Math.max(2, (height - panelH) / 2);

        // Header bar View-Mode switcher ([Подробно] / [Компактно]) persisted across sessions
        addRenderableWidget(new OritechButton(
                left + panelW - 134, top + 3, 62, 13,
                tr("accel.rs.mode_detailed"),
                viewMode == ViewMode.DETAILED ? OritechTheme.ButtonStyle.ORANGE : OritechTheme.ButtonStyle.DARK,
                tr("accel.rs.mode_detailed_tip"),
                b -> setViewMode(ViewMode.DETAILED)));
        addRenderableWidget(new OritechButton(
                left + panelW - 70, top + 3, 64, 13,
                tr("accel.rs.mode_compact"),
                viewMode == ViewMode.COMPACT ? OritechTheme.ButtonStyle.ORANGE : OritechTheme.ButtonStyle.DARK,
                tr("accel.rs.mode_compact_tip"),
                b -> setViewMode(ViewMode.COMPACT)));

        if (hasTabs) {
            if (viewMode == ViewMode.COMPACT) {
                int tabY = top + 51;
                int leftTabW = 175;
                int rightTabW = (panelW - 16) - leftTabW - 2;
                simpleTabBtn = addRenderableWidget(new OritechButton(
                        left + 8, tabY, leftTabW, 13,
                        tr("accel.rs.tab_simple"),
                        tabStyle(CalibrationMethod.SIMPLE_DUST),
                        tr("accel.rs.tab_simple_tip"),
                        b -> setCalibrationMethod(CalibrationMethod.SIMPLE_DUST)));
                compactTabBtn = addRenderableWidget(new OritechButton(
                        left + 8 + leftTabW + 2, tabY, rightTabW, 13,
                        tr("accel.rs.tab_compact"),
                        tabStyle(CalibrationMethod.COMPACT),
                        tr("accel.rs.tab_compact_tip"),
                        b -> setCalibrationMethod(CalibrationMethod.COMPACT)));
            } else {
                int tabY = top + BODY_TOP_OFF;
                simpleTabBtn = addRenderableWidget(new OritechButton(
                        left + LEFT_COL_X_OFF, tabY, 127, TAB_H,
                        tr("accel.rs.tab_simple"),
                        tabStyle(CalibrationMethod.SIMPLE_DUST),
                        tr("accel.rs.tab_simple_tip"),
                        b -> setCalibrationMethod(CalibrationMethod.SIMPLE_DUST)));
                compactTabBtn = addRenderableWidget(new OritechButton(
                        left + LEFT_COL_X_OFF + 129, tabY, LEFT_COL_W - 129, TAB_H,
                        tr("accel.rs.tab_compact"),
                        tabStyle(CalibrationMethod.COMPACT),
                        tr("accel.rs.tab_compact_tip"),
                        b -> setCalibrationMethod(CalibrationMethod.COMPACT)));
            }
        } else {
            simpleTabBtn = null;
            compactTabBtn = null;
        }

        int btnY = top + panelH - 24;
        boolean compact = viewMode == ViewMode.COMPACT;
        int sensorBtnW = compact ? 116 : 128;
        int targetBtnW = compact ? 128 : 140;
        int doneBtnW = compact ? 84 : 96;

        var focusSensorBtn = addRenderableWidget(new OritechButton(
                left + 8, btnY, sensorBtnW, 18,
                tr("accel.rs.focus_sensor"),
                OritechTheme.ButtonStyle.DARK,
                tr("accel.rs.focus_sensor_tip"),
                b -> {
                    if (guide.hasSensor()) {
                        WB.focusPreviewOn(guide.sensorCell().getX(), guide.sensorCell().getZ(), 3.4f);
                        onClose();
                    }
                }));
        focusSensorBtn.active = guide.hasSensor();

        BlockPos targetFocusCell;
        Component targetFocusLabel;
        if (guide.effectiveMode() == AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH && guide.hasSwitchRing()) {
            targetFocusCell = guide.switchRingCell();
            targetFocusLabel = tr("accel.rs.focus_switch");
        } else if (guide.hasController2()) {
            targetFocusCell = guide.controller2().cell();
            targetFocusLabel = tr("accel.rs.focus_ctrl2");
        } else if (guide.hasController1()) {
            targetFocusCell = guide.controller1().cell();
            targetFocusLabel = tr("accel.rs.focus_ctrl1");
        } else {
            targetFocusCell = null;
            targetFocusLabel = tr("accel.rs.focus_ctrl1");
        }
        var focusTargetBtn = addRenderableWidget(new OritechButton(
                left + 8 + sensorBtnW + 4, btnY, targetBtnW, 18,
                targetFocusLabel,
                OritechTheme.ButtonStyle.DARK,
                tr("accel.rs.focus_target_tip"),
                b -> {
                    if (targetFocusCell != null) {
                        WB.focusPreviewOn(targetFocusCell.getX(), targetFocusCell.getZ(), 3.4f);
                        onClose();
                    }
                }));
        focusTargetBtn.active = targetFocusCell != null;

        addRenderableWidget(new OritechButton(
                left + panelW - 8 - doneBtnW, btnY, doneBtnW, 18,
                Component.translatable("gui.done"),
                OritechTheme.ButtonStyle.ORANGE,
                null,
                b -> onClose()));

        rebuildContent();
    }

    private OritechTheme.ButtonStyle tabStyle(CalibrationMethod target) {
        return method == target ? OritechTheme.ButtonStyle.ORANGE : OritechTheme.ButtonStyle.DARK;
    }

    /** Switches between Detailed and Compact window modes, saving the choice as the new default. */
    public void setViewMode(ViewMode newMode) {
        if (newMode == null || newMode == viewMode) return;
        viewMode = newMode;
        scrollPx = 0;
        draggingScrollbar = false;
        ClientPreferences.INSTANCE.setRedstoneViewMode(newMode);
        rebuildWidgets();
    }

    /** Switches between Dust-line and Block/Lectern filter recipes, saving the choice as the new default. */
    public void setCalibrationMethod(CalibrationMethod newMethod) {
        if (newMethod == null || newMethod == method) return;
        method = newMethod;
        scrollPx = 0;
        ClientPreferences.INSTANCE.setRedstoneFilterMethod(newMethod);
        if (simpleTabBtn != null) simpleTabBtn.setStyle(tabStyle(CalibrationMethod.SIMPLE_DUST));
        if (compactTabBtn != null) compactTabBtn.setStyle(tabStyle(CalibrationMethod.COMPACT));
        rebuildContent();
    }

    /** Programmatic helper for setting pixel scroll offset in Detailed mode. */
    public void setScrollPx(int newScrollPx) {
        scrollPx = clampScroll(newScrollPx, lastContentH, Math.max(1, cardsViewportH() - 6));
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (viewMode == ViewMode.DETAILED) {
            int viewH = Math.max(1, cardsViewportH() - 6);
            if (key == GLFW.GLFW_KEY_DOWN) {
                scrollPx = clampScroll(scrollPx + 18, lastContentH, viewH);
                return true;
            }
            if (key == GLFW.GLFW_KEY_UP) {
                scrollPx = clampScroll(scrollPx - 18, lastContentH, viewH);
                return true;
            }
            if (key == GLFW.GLFW_KEY_PAGE_DOWN) {
                scrollPx = clampScroll(scrollPx + Math.max(40, viewH - 24), lastContentH, viewH);
                return true;
            }
            if (key == GLFW.GLFW_KEY_PAGE_UP) {
                scrollPx = clampScroll(scrollPx - Math.max(40, viewH - 24), lastContentH, viewH);
                return true;
            }
            if (key == GLFW.GLFW_KEY_HOME) {
                scrollPx = 0;
                return true;
            }
            if (key == GLFW.GLFW_KEY_END) {
                scrollPx = clampScroll(Integer.MAX_VALUE, lastContentH, viewH);
                return true;
            }
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (viewMode == ViewMode.DETAILED) {
            int vx = cardsViewportX(), vy = cardsViewportY(), vw = cardsViewportW(), vh = cardsViewportH();
            if (dy != 0 && mx >= vx && mx < vx + vw && my >= vy && my < vy + vh) {
                int step = (minecraft != null && minecraft.hasShiftDown()) ? 44 : 20;
                scrollPx = clampScroll(scrollPx + (dy < 0 ? step : -step), lastContentH, Math.max(1, vh - 6));
                return true;
            }
        }
        return super.mouseScrolled(mx, my, dx, dy);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (viewMode == ViewMode.DETAILED && event.button() == 0) {
            int vx = cardsViewportX(), vy = cardsViewportY(), vw = cardsViewportW(), vh = cardsViewportH();
            int innerH = Math.max(1, vh - 6);
            if (lastContentH > innerH && event.x() >= vx + vw - 9 && event.x() < vx + vw
                    && event.y() >= vy && event.y() < vy + vh) {
                draggingScrollbar = true;
                updateScrollFromMouseY(event.y());
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (draggingScrollbar && event.button() == 0) {
            updateScrollFromMouseY(event.y());
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (draggingScrollbar && event.button() == 0) {
            draggingScrollbar = false;
            return true;
        }
        return super.mouseReleased(event);
    }

    private void updateScrollFromMouseY(double my) {
        int vy = cardsViewportY(), vh = cardsViewportH();
        int innerH = Math.max(1, vh - 6);
        int maxScroll = Math.max(0, lastContentH - innerH);
        if (maxScroll <= 0) {
            scrollPx = 0;
            return;
        }
        int trackTop = vy + 3;
        int trackH = Math.max(1, vh - 6);
        int thumbH = Math.max(16, trackH * innerH / Math.max(1, lastContentH));
        double usable = Math.max(1.0, trackH - thumbH);
        double frac = Math.clamp((my - trackTop - thumbH / 2.0) / usable, 0.0, 1.0);
        scrollPx = clampScroll((int) Math.round(frac * maxScroll), lastContentH, innerH);
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        if (cachedContentMethod != method) rebuildContent();

        g.fill(0, 0, width, height, 0xAC101216);
        OritechTheme.panel(g, left, top, panelW, panelH);
        OritechTheme.headerBar(g, left + 1, top + 1, panelW - 2, 18);

        String msUnit = tr("accel.unit.ms").getString();
        String unit = guide.isEnergyRecipe() ? "J" : msUnit;
        Component headerTitle = viewMode == ViewMode.COMPACT
                ? Component.literal(tr("accel.rs.title_compact").getString() + " • " + guide.targetSpeed() + " " + unit)
                : Component.literal(title.getString() + " • " + guide.targetSpeed() + " " + unit);
        text.line(g, font, headerTitle, left + 8, top + 6, panelW - 146, OritechTheme.TEXT_LIGHT, false);

        var pendingTooltip = new ArrayList<Component>();

        if (viewMode == ViewMode.COMPACT) {
            // Compact small window (368x176 with filter tabs / 368x162 without): 4-node schematic + Dust/No-Dust tabs + 6-row cheat sheet
            drawFlowBanner(g, left + 8, top + 21, panelW - 16, 28, mouseX, mouseY, pendingTooltip);
            int sheetY = showMethodTabs() ? top + 66 : top + 52;
            drawCompactCheatSheet(g, left + 8, sheetY, panelW - 16, (top + panelH - 28) - sheetY);
        } else {
            // Detailed full window (412x238): 4-node banner + scrollable beginner cards + 15-level table
            drawFlowBanner(g, left + 8, top + 21, panelW - 16, 30, mouseX, mouseY, pendingTooltip);
            drawCardsPanel(g, cardsViewportX(), cardsViewportY(), cardsViewportW(), cardsViewportH());
            drawComparatorTable(g, left + RIGHT_COL_X_OFF, top + BODY_TOP_OFF, RIGHT_COL_W, BODY_H, mouseX, mouseY, pendingTooltip);
        }

        super.extractRenderState(g, mouseX, mouseY, partialTick);

        if (!pendingTooltip.isEmpty()) {
            g.setComponentTooltipForNextFrame(font, pendingTooltip, mouseX, mouseY);
        }
    }

    /** Pure, testable selector for Top Flow Banner Node #3 subtitle matching the active calibration method. */
    static Component resolveFilterNodeSubtitle(AcceleratorRedstoneGuide.Guide guide, CalibrationMethod method) {
        if (guide == null || guide.triggerComparatorLevel() <= 1) {
            return tr("accel.rs.node_repeater");
        }
        CalibrationMethod active = method == null ? CalibrationMethod.SIMPLE_DUST : method;
        if (active == CalibrationMethod.SIMPLE_DUST) {
            return tr("accel.rs.node_dust", guide.dustCountBeforeRepeater());
        }
        if (guide.canUseRedstoneBlockDirect()) {
            return tr("accel.rs.node_rs_block");
        }
        return tr("accel.rs.node_lectern", guide.lecternPageOf15());
    }

    /** Pure, testable scroll clamping helper for the scrollable step-card viewport. */
    static int clampScroll(int scrollPx, int contentH, int viewportH) {
        int maxScroll = Math.max(0, contentH - Math.max(1, viewportH));
        return Math.clamp(scrollPx, 0, maxScroll);
    }

    private void drawFlowBanner(GuiGraphicsExtractor g, int x, int y, int w, int h,
                                int mx, int my, List<Component> tipOut) {
        OritechTheme.inset(g, x, y, w, h);
        int boxY = y + 3;
        int boxH = h - 6;
        int arrowW = w < 370 ? 9 : 12;
        int padX = w < 370 ? 4 : 5;
        int boxW = (w - padX * 2 - arrowW * 3) / 4;
        int bx = x + padX;
        String msUnit = tr("accel.unit.ms").getString();

        if (guide.effectiveMode() == AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER
                || guide.effectiveMode() == AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH) {
            boolean isSwitch = guide.effectiveMode() == AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH;

            drawNode(g, bx, boxY, boxW, boxH, 0xFF8C7AFF,
                    tr("accel.rs.node_sensor"),
                    guide.hasSensor() ? coordShort(guide.sensorCell()) : tr("accel.rs.missing_short"));
            if (inRect(mx, my, bx, boxY, boxW, boxH)) {
                tipOut.add(tr("accel.rs.banner_tip_sensor").copy().withStyle(ChatFormatting.WHITE));
            }
            drawArrow(g, bx + boxW, boxY + boxH / 2 - 4, arrowW);
            bx += boxW + arrowW;

            drawNode(g, bx, boxY, boxW, boxH, OritechTheme.ORANGE_BRIGHT,
                    tr("accel.rs.node_comp", guide.triggerComparatorLevel()),
                    Component.literal(">" + (guide.triggerMinSpeed() - 1) + " " + msUnit));
            if (inRect(mx, my, bx, boxY, boxW, boxH)) {
                tipOut.add(tr("accel.rs.banner_tip_comp",
                        guide.triggerComparatorLevel(), guide.triggerMinSpeed() - 1)
                        .copy().withStyle(ChatFormatting.GOLD));
                if (guide.directComparatorLevel() < guide.triggerComparatorLevel()) {
                    int directMin = AcceleratorConfig.minSpeedForComparator(guide.directComparatorLevel());
                    tipOut.add(tr("accel.rs.table_tip_early",
                            guide.directComparatorLevel(), directMin, guide.triggerComparatorLevel())
                            .copy().withStyle(ChatFormatting.YELLOW));
                }
            }
            drawArrow(g, bx + boxW, boxY + boxH / 2 - 4, arrowW);
            bx += boxW + arrowW;

            Component filterTitle = guide.triggerComparatorLevel() <= 1
                    ? tr("accel.rs.node_direct") : tr("accel.rs.node_filter");
            Component filterSub = resolveFilterNodeSubtitle(guide, method);
            drawNode(g, bx, boxY, boxW, boxH, 0xFFFF5959, filterTitle, filterSub);
            if (inRect(mx, my, bx, boxY, boxW, boxH)) {
                tipOut.add(filterNodeTooltip().copy().withStyle(ChatFormatting.AQUA));
            }
            drawArrow(g, bx + boxW, boxY + boxH / 2 - 4, arrowW);
            bx += boxW + arrowW;

            if (isSwitch) {
                drawNode(g, bx, boxY, boxW, boxH, 0xFFE83A6F,
                        tr("accel.rs.node_switch"),
                        guide.hasSwitchRing() ? coordShort(guide.switchRingCell()) : tr("accel.rs.missing_short"));
                if (inRect(mx, my, bx, boxY, boxW, boxH)) {
                    tipOut.add(tr("accel.rs.banner_tip_switch").copy().withStyle(ChatFormatting.GREEN));
                }
            } else {
                drawNode(g, bx, boxY, boxW, boxH, OritechTheme.STATUS_OK,
                        tr("accel.rs.node_dropper_c2"),
                        guide.hasController2() ? coordShort(guide.controller2().cell()) : Component.literal("—"));
                if (inRect(mx, my, bx, boxY, boxW, boxH)) {
                    tipOut.add(tr("accel.rs.banner_tip_c2").copy().withStyle(ChatFormatting.GREEN));
                }
            }
        } else if (guide.effectiveMode() == AcceleratorSimulation.InjectionMode.SIMULTANEOUS_COLLIDER) {
            int wideW = (w - 10 - arrowW * 2) / 3;
            drawNode(g, bx, boxY, wideW, boxH, 0xFFFF5959,
                    tr("accel.rs.node_pulse"), tr("accel.rs.node_same_tick"));
            if (inRect(mx, my, bx, boxY, wideW, boxH)) {
                tipOut.add(tr("accel.rs.banner_tip_simul").copy().withStyle(ChatFormatting.WHITE));
            }
            drawArrow(g, bx + wideW, boxY + boxH / 2 - 4, arrowW);
            bx += wideW + arrowW;
            drawNode(g, bx, boxY, wideW, boxH, OritechTheme.ORANGE_BRIGHT,
                    tr("accel.rs.node_dropper_c1"),
                    guide.hasController1() ? coordShort(guide.controller1().cell()) : Component.literal("—"));
            drawArrow(g, bx + wideW, boxY + boxH / 2 - 4, arrowW);
            bx += wideW + arrowW;
            drawNode(g, bx, boxY, wideW, boxH, OritechTheme.STATUS_OK,
                    tr("accel.rs.node_dropper_c2"),
                    guide.hasController2() ? coordShort(guide.controller2().cell()) : Component.literal("—"));
        } else {
            text.paragraph(g, font, tr("accel.rs.loop_banner"), x + 8, y + 5, w - 16, 2, OritechTheme.TEXT_MUTED);
        }
    }

    private Component filterNodeTooltip() {
        if (guide.triggerComparatorLevel() <= 1) return tr("accel.rs.banner_tip_filter_lvl1");
        if (method == CalibrationMethod.SIMPLE_DUST) {
            return tr("accel.rs.banner_tip_filter_dust",
                    guide.dustCountBeforeRepeater(), guide.triggerComparatorLevel());
        }
        if (guide.canUseRedstoneBlockDirect()) return tr("accel.rs.banner_tip_filter_compact15");
        return tr("accel.rs.banner_tip_filter_lectern", guide.triggerComparatorLevel(), guide.lecternPageOf15());
    }

    private void drawNode(GuiGraphicsExtractor g, int x, int y, int w, int h, int accent, Component line1, Component line2) {
        g.fill(x, y, x + w, y + h, 0xFF1A1E24);
        g.fill(x, y, x + w, y + 2, accent);
        g.outline(x, y, w, h, 0xFF3E4652);
        int l1y = h <= 22 ? y + 2 : y + 3;
        int l2y = h <= 22 ? y + 12 : y + 13;
        text.line(g, font, line1, x + 3, l1y, w - 6, OritechTheme.TEXT_LIGHT, true);
        text.line(g, font, line2, x + 3, l2y, w - 6, accent, true);
    }

    private void drawArrow(GuiGraphicsExtractor g, int x, int y, int w) {
        text.line(g, font, Component.literal("→"), x, y, w, OritechTheme.CYAN_BRIGHT, true);
    }

    private void drawCompactCheatSheet(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        OritechTheme.inset(g, x, y, w, h);
        int rowH = cachedCompactRows.size() >= 6 ? 12 : 13;
        int ry = y + 4;
        int textX = x + 21;
        int textW = w - 26;
        var pose = g.pose();
        for (int i = 0; i < cachedCompactRows.size(); i++) {
            var row = cachedCompactRows.get(i);
            if ((i & 1) == 1) {
                g.fill(x + 2, ry - 1, x + w - 2, ry + rowH - 1, 0x16FFFFFF);
            }
            if (!row.icon().isEmpty()) {
                pose.pushMatrix();
                pose.translate(x + 5, ry - 1);
                pose.scale(0.75f, 0.75f);
                g.fakeItem(row.icon(), 0, 0);
                pose.popMatrix();
            }
            text.line(g, font, row.text(), textX, ry + 1, textW, row.color(), false);
            ry += rowH;
        }
    }

    private void rebuildContent() {
        cachedContentMethod = method;
        var cards = new ArrayList<GuideCard>();
        var compact = new ArrayList<CompactRow>();

        ReactorConfigPayload.CollisionRecipe recipe = WB.goalMode == AcceleratorDesigner.GoalMode.COLLISION_RECIPE
                ? WB.selectedRecipe() : null;
        ItemStack iconA;
        ItemStack iconB;
        ItemStack iconOut;
        String nameOut;
        if (WB.goalMode == AcceleratorDesigner.GoalMode.END_PORTAL) {
            iconA = new ItemStack(Items.ENDER_PEARL);
            iconB = new ItemStack(Items.ENDER_PEARL);
            iconOut = new ItemStack(Items.END_PORTAL_FRAME);
            nameOut = tr("accel.goal.end_portal").getString();
        } else if (WB.goalMode == AcceleratorDesigner.GoalMode.NETHER_PORTAL) {
            iconA = new ItemStack(Items.FIRE_CHARGE);
            iconB = new ItemStack(Items.FIRE_CHARGE);
            iconOut = new ItemStack(Items.OBSIDIAN);
            nameOut = tr("accel.goal.nether_portal").getString();
        } else {
            iconA = firstValidIcon(recipe != null ? recipe.inputAIds() : List.of());
            iconB = firstValidIcon(recipe != null ? recipe.inputBIds() : List.of());
            iconOut = validIcon(recipe != null ? recipe.outputId() : null);
            nameOut = !iconOut.isEmpty() ? iconOut.getHoverName().getString() : tr("accel.rs.item_out_fallback").getString();
        }

        String nameA = !iconA.isEmpty() ? iconA.getHoverName().getString() : tr("accel.rs.item_a_fallback").getString();
        String nameB = !iconB.isEmpty() ? iconB.getHoverName().getString() : tr("accel.rs.item_b_fallback").getString();

        ItemStack iconCtrl = validIcon(AcceleratorParts.CONTROLLER_BLOCK);
        ItemStack iconSensor = validIcon(AcceleratorParts.SENSOR_BLOCK);
        ItemStack iconRing = validIcon(AcceleratorParts.RING_BLOCK);
        ItemStack iconMotor = validIcon(AcceleratorParts.MOTOR_BLOCK);
        ItemStack iconDropper = new ItemStack(Items.DROPPER);
        ItemStack iconComparator = new ItemStack(Items.COMPARATOR);
        ItemStack iconDust = new ItemStack(Items.REDSTONE);
        ItemStack iconRepeater = new ItemStack(Items.REPEATER);
        ItemStack iconRsBlock = new ItemStack(Items.REDSTONE_BLOCK);
        ItemStack iconLectern = new ItemStack(Items.LECTERN);
        ItemStack iconBook = new ItemStack(Items.WRITABLE_BOOK);
        ItemStack iconHopper = new ItemStack(Items.HOPPER);

        String c1 = guide.hasController1() ? formatCoord(guide.controller1().cell()) : "—";
        String c2 = guide.hasController2() ? formatCoord(guide.controller2().cell()) : "—";
        String sCoord = guide.hasSensor() ? formatCoord(guide.sensorCell()) : "—";
        String swCoord = guide.hasSwitchRing() ? formatCoord(guide.switchRingCell()) : "—";

        if (WB.layout.hasRedstone()) {
            cards.add(new GuideCard(
                    OritechTheme.STATUS_OK,
                    iconList(iconDropper, iconRepeater, iconDust),
                    tr("accel.rs.card_plug_play_title"),
                    List.of(new CardParagraph(tr("accel.rs.card_plug_play_body"), 0xFFD8F7E3))));
        }

        if (guide.usesSpeedTrigger() && !guide.hasSensor()) {
            cards.add(new GuideCard(
                    OritechTheme.STATUS_ALERT,
                    iconList(iconSensor),
                    tr("accel.rs.card_no_sensor_title"),
                    List.of(new CardParagraph(tr("accel.rs.card_no_sensor_body"), 0xFFFFD0D0))));
        }

        if (guide.effectiveMode() == AcceleratorSimulation.InjectionMode.DELAYED_COLLIDER) {
            cards.add(new GuideCard(
                    OritechTheme.CYAN_BRIGHT,
                    iconList(iconOut.isEmpty() ? iconCtrl : iconOut),
                    tr("accel.rs.card_overview_delayed_title"),
                    List.of(new CardParagraph(
                            tr("accel.rs.card_overview_delayed_body", nameOut, guide.targetSpeed()),
                            0xFFDCE2EC))));
            cards.add(new GuideCard(
                    0xFFF2CF42,
                    iconList(iconCtrl, iconDropper, iconA),
                    tr("accel.rs.card_c1_title", c1),
                    List.of(new CardParagraph(tr("accel.rs.card_c1_delayed_body", nameA), 0xFFDCE2EC))));
            cards.add(buildSensorCard(sCoord, iconSensor, iconComparator));
            cards.add(buildFilterCard(iconComparator, iconDust, iconRepeater, iconRsBlock, iconLectern, iconBook));
            cards.add(new GuideCard(
                    OritechTheme.STATUS_OK,
                    iconList(iconRepeater, iconDropper, iconB),
                    tr("accel.rs.card_c2_title", c2),
                    List.of(new CardParagraph(tr("accel.rs.card_c2_body", nameB), 0xFFDCE2EC))));
            cards.add(buildDelayAndRoutingCard(true, iconRepeater, iconDust, iconRing));
            boolean itemOutput = WB.goalMode == AcceleratorDesigner.GoalMode.COLLISION_RECIPE;
            cards.add(buildFinishCard(true, nameOut, iconHopper, iconOut, iconMotor));

            // Compact 6-row single-glance cheat sheet
            compact.add(new CompactRow(iconCtrl, tr("accel.rs.compact_c1_delayed", c1, nameA), OritechTheme.TEXT_LIGHT));
            compact.add(new CompactRow(iconComparator,
                    guide.hasSensor()
                            ? tr("accel.rs.compact_sensor", sCoord, guide.triggerComparatorLevel(), guide.triggerMinSpeed() - 1)
                            : tr("accel.rs.compact_no_sensor"),
                    guide.hasSensor() ? OritechTheme.CYAN_BRIGHT : OritechTheme.STATUS_ALERT));
            compact.add(buildCompactFilterRow(iconDust, iconRsBlock, iconLectern, iconRepeater));
            compact.add(new CompactRow(iconDropper, tr("accel.rs.compact_c2", c2, nameB), OritechTheme.STATUS_OK));
            compact.add(buildCompactPowerRow(itemOutput, iconHopper, iconMotor));
            compact.add(new CompactRow(iconRepeater, tr("accel.rs.compact_delay_warn"), OritechTheme.STATUS_WARN));
        } else if (guide.effectiveMode() == AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH) {
            ItemStack goalIcon = switch (WB.goalMode) {
                case NETHER_PORTAL -> new ItemStack(Items.OBSIDIAN);
                case END_PORTAL -> new ItemStack(Items.END_PORTAL_FRAME);
                case BLACK_HOLE -> validIcon("oritech:black_hole_block");
                default -> iconRing;
            };
            cards.add(new GuideCard(
                    OritechTheme.CYAN_BRIGHT,
                    iconList(goalIcon.isEmpty() ? iconRing : goalIcon),
                    tr("accel.rs.card_overview_switch_title"),
                    List.of(new CardParagraph(
                            tr("accel.rs.card_overview_switch_body", guide.targetSpeed()),
                            0xFFDCE2EC))));
            cards.add(new GuideCard(
                    0xFFF2CF42,
                    iconList(iconCtrl, iconDropper),
                    tr("accel.rs.card_c1_title", c1),
                    List.of(new CardParagraph(tr("accel.rs.card_c1_switch_body"), 0xFFDCE2EC))));
            cards.add(buildSensorCard(sCoord, iconSensor, iconComparator));
            cards.add(buildFilterCard(iconComparator, iconDust, iconRepeater, iconRsBlock, iconLectern, iconBook));
            var swParagraphs = new ArrayList<CardParagraph>(2);
            swParagraphs.add(new CardParagraph(tr("accel.rs.card_sw_body"), 0xFFDCE2EC));
            if (WB.goalMode == AcceleratorDesigner.GoalMode.BLACK_HOLE) {
                swParagraphs.add(new CardParagraph(tr("accel.rs.card_sw_black_hole"), OritechTheme.STATUS_WARN));
            }
            cards.add(new GuideCard(
                    0xFFE83A6F,
                    iconList(iconRepeater, iconRing),
                    tr("accel.rs.card_sw_title", swCoord),
                    swParagraphs));
            cards.add(buildDelayAndRoutingCard(false, iconRepeater, iconDust, iconRing));
            cards.add(buildFinishCard(false, nameOut, iconHopper, iconOut, iconMotor));

            // Compact 6-row cheat sheet for Switch Ejector
            compact.add(new CompactRow(iconCtrl, tr("accel.rs.compact_c1_switch", c1), OritechTheme.TEXT_LIGHT));
            compact.add(new CompactRow(iconComparator,
                    guide.hasSensor()
                            ? tr("accel.rs.compact_sensor", sCoord, guide.triggerComparatorLevel(), guide.triggerMinSpeed() - 1)
                            : tr("accel.rs.compact_no_sensor"),
                    guide.hasSensor() ? OritechTheme.CYAN_BRIGHT : OritechTheme.STATUS_ALERT));
            compact.add(buildCompactFilterRow(iconDust, iconRsBlock, iconLectern, iconRepeater));
            compact.add(new CompactRow(iconRing, tr("accel.rs.compact_sw", swCoord), 0xFFFF7AA2));
            compact.add(buildCompactPowerRow(false, iconHopper, iconMotor));
            compact.add(new CompactRow(iconRepeater, tr("accel.rs.compact_delay_warn"), OritechTheme.STATUS_WARN));
        } else if (guide.effectiveMode() == AcceleratorSimulation.InjectionMode.SIMULTANEOUS_COLLIDER) {
            cards.add(new GuideCard(
                    OritechTheme.ORANGE_BRIGHT,
                    iconList(iconDropper, iconA, iconB),
                    tr("accel.rs.card_simul_1_title"),
                    List.of(new CardParagraph(
                            tr("accel.rs.card_simul_1_body", c1, nameA, c2, nameB),
                            0xFFDCE2EC))));
            cards.add(new GuideCard(
                    OritechTheme.STATUS_WARN,
                    iconList(iconRepeater),
                    tr("accel.rs.card_simul_2_title"),
                    List.of(new CardParagraph(tr("accel.rs.card_simul_2_body"), 0xFFF5DFB0))));
            boolean itemOutput = WB.goalMode == AcceleratorDesigner.GoalMode.COLLISION_RECIPE;
            cards.add(buildFinishCard(true, nameOut, iconHopper, iconOut, iconMotor));

            compact.add(new CompactRow(iconDropper, tr("accel.rs.compact_simul_1", c1, nameA, c2, nameB), OritechTheme.TEXT_LIGHT));
            compact.add(new CompactRow(iconRepeater, tr("accel.rs.compact_simul_2"), OritechTheme.CYAN_BRIGHT));
            compact.add(new CompactRow(iconComparator, tr("accel.rs.compact_simul_tip"), OritechTheme.STATUS_WARN));
            compact.add(buildCompactPowerRow(itemOutput, iconHopper, iconMotor));
        } else {
            cards.add(new GuideCard(
                    OritechTheme.CYAN_BRIGHT,
                    iconList(iconCtrl, iconRing),
                    tr("accel.rs.card_loop_1_title"),
                    List.of(new CardParagraph(tr("accel.rs.card_loop_1_body"), 0xFFDCE2EC))));
            cards.add(new GuideCard(
                    OritechTheme.ORANGE_BRIGHT,
                    iconList(iconSensor, iconMotor),
                    tr("accel.rs.card_loop_2_title"),
                    List.of(new CardParagraph(tr("accel.rs.card_loop_2_body"), 0xFFDCE2EC))));

            compact.add(new CompactRow(iconCtrl, tr("accel.rs.compact_loop_1", c1), OritechTheme.TEXT_LIGHT));
            compact.add(new CompactRow(iconDropper, tr("accel.rs.compact_loop_2"), OritechTheme.CYAN_BRIGHT));
            compact.add(new CompactRow(iconRing, tr("accel.rs.compact_loop_3"), OritechTheme.ORANGE_BRIGHT));
            compact.add(buildCompactPowerRow(false, iconHopper, iconMotor));
        }

        cachedCards = List.copyOf(cards);
        cachedCompactRows = List.copyOf(compact);
    }

    /** Pure, testable selector for Compact-mode Row #3 matching the active Dust / No-Dust filter tab. */
    static Component resolveCompactFilterRowText(AcceleratorRedstoneGuide.Guide guide, CalibrationMethod method) {
        if (guide == null || guide.triggerComparatorLevel() <= 1) {
            return tr("accel.rs.compact_filter_lvl1");
        }
        CalibrationMethod active = method == null ? CalibrationMethod.SIMPLE_DUST : method;
        int lvl = guide.triggerComparatorLevel();
        if (active == CalibrationMethod.SIMPLE_DUST) {
            return tr("accel.rs.compact_filter_dust", lvl, guide.dustCountBeforeRepeater());
        }
        if (guide.canUseRedstoneBlockDirect()) {
            return tr("accel.rs.compact_filter_rsblock");
        }
        return tr("accel.rs.compact_filter_lectern", lvl, guide.lecternPageOf15());
    }

    private CompactRow buildCompactFilterRow(ItemStack iconDust, ItemStack iconRsBlock,
                                             ItemStack iconLectern, ItemStack iconRepeater) {
        int lvl = guide.triggerComparatorLevel();
        ItemStack ic;
        if (lvl <= 1) {
            ic = iconRepeater;
        } else if (method == CalibrationMethod.SIMPLE_DUST) {
            ic = iconDust;
        } else if (guide.canUseRedstoneBlockDirect()) {
            ic = iconRsBlock;
        } else {
            ic = iconLectern;
        }
        return new CompactRow(ic, resolveCompactFilterRowText(guide, method), OritechTheme.ORANGE_BRIGHT);
    }

    private CompactRow buildCompactPowerRow(boolean withHoppers, ItemStack iconHopper, ItemStack iconMotor) {
        ItemStack ic = withHoppers ? iconHopper : iconMotor;
        if (guide.singleTickMotorOverload()) {
            return new CompactRow(iconMotor,
                    tr("accel.rs.compact_power_overload", formatRfShort(guide.peakMotorRfPerTick())),
                    OritechTheme.STATUS_ALERT);
        }
        if (withHoppers) {
            if (guide.needsContinuousMotorPower()) {
                return new CompactRow(ic,
                        tr("accel.rs.compact_finish_cables", guide.motorCount(), formatRfShort(guide.peakMotorRfPerTick())),
                        OritechTheme.STATUS_WARN);
            }
            return new CompactRow(ic, tr("accel.rs.compact_finish_ok", guide.motorCount()), OritechTheme.TEXT_MUTED);
        }
        if (guide.needsContinuousMotorPower()) {
            return new CompactRow(iconMotor,
                    tr("accel.rs.compact_power_cables_only", guide.motorCount(), formatRfShort(guide.peakMotorRfPerTick())),
                    OritechTheme.STATUS_WARN);
        }
        return new CompactRow(iconMotor, tr("accel.rs.compact_power_ok_only", guide.motorCount()), OritechTheme.TEXT_MUTED);
    }

    private GuideCard buildSensorCard(String sCoord, ItemStack iconSensor, ItemStack iconComparator) {
        var lines = new ArrayList<CardParagraph>(2);
        lines.add(new CardParagraph(
                tr("accel.rs.card_sensor_body", guide.triggerComparatorLevel(), guide.triggerMinSpeed() - 1),
                0xFFDCE2EC));
        if (guide.directComparatorLevel() < guide.triggerComparatorLevel()) {
            int directMin = AcceleratorConfig.minSpeedForComparator(guide.directComparatorLevel());
            lines.add(new CardParagraph(
                    tr("accel.rs.card_sensor_why_level",
                            guide.triggerComparatorLevel(), guide.directComparatorLevel(),
                            guide.directComparatorLevel(), directMin,
                            guide.triggerComparatorLevel()),
                    OritechTheme.STATUS_WARN));
        }
        return new GuideCard(
                0xFF9D8CFF,
                iconList(iconSensor, iconComparator),
                tr("accel.rs.card_sensor_title", sCoord),
                lines);
    }

    private GuideCard buildFilterCard(ItemStack iconComparator, ItemStack iconDust, ItemStack iconRepeater,
                                      ItemStack iconRsBlock, ItemStack iconLectern, ItemStack iconBook) {
        int lvl = guide.triggerComparatorLevel();
        var lines = new ArrayList<CardParagraph>(2);
        List<ItemStack> icons;

        if (lvl <= 1) {
            icons = iconList(iconRepeater);
            lines.add(new CardParagraph(tr("accel.rs.card_filter_lvl1_body"), 0xFFDCE2EC));
        } else if (method == CalibrationMethod.SIMPLE_DUST) {
            icons = iconList(iconDust, iconRepeater);
            int dust = guide.dustCountBeforeRepeater();
            lines.add(new CardParagraph(
                    tr("accel.rs.card_filter_dust_body", dust, dust, lvl - 1, lvl),
                    0xFFDCE2EC));
        } else if (guide.canUseRedstoneBlockDirect()) {
            icons = iconList(iconComparator, iconRsBlock);
            lines.add(new CardParagraph(tr("accel.rs.card_filter_rsblock_body"), 0xFFDCE2EC));
        } else {
            icons = iconList(iconLectern, iconBook, iconComparator);
            lines.add(new CardParagraph(
                    tr("accel.rs.card_filter_lectern_body",
                            guide.dustCountBeforeRepeater(), guide.lecternPageOf15(), lvl),
                    0xFFDCE2EC));
        }

        if (guide.needsPostMaxDelay()) {
            lines.add(new CardParagraph(
                    tr("accel.rs.card_filter_over15k", Math.max(1, guide.recommendedExtraRepeaters())),
                    OritechTheme.STATUS_WARN));
        }

        return new GuideCard(
                OritechTheme.ORANGE_BRIGHT,
                icons,
                tr("accel.rs.card_filter_title", lvl),
                lines);
    }

    private GuideCard buildDelayAndRoutingCard(boolean isCollider, ItemStack iconRepeater,
                                               ItemStack iconDust, ItemStack iconRing) {
        var lines = new ArrayList<CardParagraph>(3);
        lines.add(new CardParagraph(tr("accel.rs.card_delay_physics"), 0xFFF5DFB0));
        lines.add(new CardParagraph(
                tr(isCollider ? "accel.rs.card_delay_colocate_c2" : "accel.rs.card_delay_colocate_sw"),
                0xFFDCE2EC));
        lines.add(new CardParagraph(tr("accel.rs.card_delay_clearance"), 0xFFFFD0D0));
        return new GuideCard(
                OritechTheme.STATUS_WARN,
                iconList(iconRepeater, iconDust, iconRing),
                tr("accel.rs.card_delay_title"),
                lines);
    }

    private GuideCard buildFinishCard(boolean includeOutput, String nameOut,
                                      ItemStack iconHopper, ItemStack iconOut, ItemStack iconMotor) {
        var lines = new ArrayList<CardParagraph>(2);
        boolean portalGoal = WB.goalMode == AcceleratorDesigner.GoalMode.END_PORTAL
                || WB.goalMode == AcceleratorDesigner.GoalMode.NETHER_PORTAL;
        if (includeOutput) {
            if (WB.goalMode == AcceleratorDesigner.GoalMode.END_PORTAL) {
                lines.add(new CardParagraph(tr("accel.rs.card_finish_end_portal"), OritechTheme.STATUS_WARN));
            } else if (WB.goalMode == AcceleratorDesigner.GoalMode.NETHER_PORTAL) {
                lines.add(new CardParagraph(tr("accel.rs.card_finish_nether_portal"), OritechTheme.STATUS_WARN));
            } else {
                lines.add(new CardParagraph(tr("accel.rs.card_finish_output", nameOut), 0xFFDCE2EC));
            }
        }
        if (guide.singleTickMotorOverload()) {
            lines.add(new CardParagraph(
                    tr("accel.rs.card_power_overload",
                            formatRfShort(guide.peakMotorRfPerTick()),
                            formatRfShort(guide.motorBufferCapacity())),
                    OritechTheme.STATUS_ALERT));
        } else if (guide.needsContinuousMotorPower()) {
            lines.add(new CardParagraph(
                    tr("accel.rs.card_power_continuous",
                            formatRfShort(guide.peakMotorRfPerTick()),
                            guide.motorCount()),
                    OritechTheme.STATUS_WARN));
        } else {
            lines.add(new CardParagraph(
                    tr("accel.rs.card_power_normal", guide.motorCount()),
                    0xFFDCE2EC));
        }
        List<ItemStack> icons = includeOutput
                ? (portalGoal ? iconList(iconOut, iconMotor) : iconList(iconHopper, iconOut, iconMotor))
                : iconList(iconMotor);
        Component title = includeOutput
                ? tr("accel.rs.card_finish_title")
                : tr("accel.rs.card_finish_power_title");
        return new GuideCard(OritechTheme.CYAN_BRIGHT, icons, title, lines);
    }

    private void drawCardsPanel(GuiGraphicsExtractor g, int vx, int vy, int vw, int vh) {
        OritechTheme.inset(g, vx, vy, vw, vh);
        int innerX = vx + 4;
        int innerY = vy + 3;
        int innerH = Math.max(1, vh - 6);
        int cardW = vw - 13;

        var cardHeights = new int[cachedCards.size()];
        int totalH = 0;
        for (int i = 0; i < cachedCards.size(); i++) {
            int ch = measureCardHeight(cachedCards.get(i), cardW);
            cardHeights[i] = ch;
            totalH += ch + (i + 1 < cachedCards.size() ? 4 : 0);
        }
        lastContentH = totalH;
        scrollPx = clampScroll(scrollPx, totalH, innerH);

        int maxScroll = Math.max(0, totalH - innerH);
        boolean showScrollHint = maxScroll > 0 && scrollPx < maxScroll - 4;
        int scissorBottom = showScrollHint ? vy + vh - 13 : vy + vh - 2;

        g.enableScissor(vx + 2, vy + 2, vx + vw - 7, scissorBottom);
        int cy = innerY - scrollPx;
        for (int i = 0; i < cachedCards.size(); i++) {
            GuideCard card = cachedCards.get(i);
            int ch = cardHeights[i];
            if (cy + ch >= vy && cy <= scissorBottom) {
                drawCard(g, card, innerX, cy, cardW, ch);
            }
            cy += ch + 4;
        }
        g.disableScissor();

        if (maxScroll > 0) {
            int sx = vx + vw - 6;
            int trackTop = vy + 3;
            int trackH = vh - 6;
            int thumbH = Math.max(16, trackH * innerH / Math.max(1, totalH));
            int sy = trackTop + (trackH - thumbH) * scrollPx / maxScroll;
            g.fill(sx, trackTop, sx + 4, trackTop + trackH, 0xFF12151A);
            g.fill(sx, sy, sx + 4, sy + thumbH, draggingScrollbar ? OritechTheme.ORANGE_HOVER : OritechTheme.ORANGE_BRIGHT);

            if (showScrollHint) {
                int hintY = vy + vh - 12;
                g.fill(vx + 2, hintY - 1, vx + vw - 7, vy + vh - 2, 0xFF13171D);
                g.fill(vx + 2, hintY - 1, vx + vw - 7, hintY, 0xFF2E3642);
                text.line(g, font, tr("accel.rs.scroll_hint"), vx + 6, hintY + 1, vw - 16, OritechTheme.CYAN_BRIGHT, true);
            }
        }
    }

    private int measureCardHeight(GuideCard card, int cardW) {
        int iconAreaW = card.icons().isEmpty() ? 0 : (card.icons().size() * 13 + 3);
        int titleW = Math.max(40, cardW - 10 - iconAreaW);
        int titleLines = Math.max(1, font.split(card.title(), titleW).size());
        int headerH = Math.max(card.icons().isEmpty() ? 10 : 13, titleLines * 9 + 1);

        int bodyW = Math.max(40, cardW - 10);
        int bodyH = 0;
        for (int i = 0; i < card.paragraphs().size(); i++) {
            int lines = Math.max(1, font.split(card.paragraphs().get(i).text(), bodyW).size());
            bodyH += lines * LINE_H;
            if (i + 1 < card.paragraphs().size()) bodyH += 3;
        }
        return 4 + headerH + 3 + bodyH + 3;
    }

    private void drawCard(GuiGraphicsExtractor g, GuideCard card, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xFF171B22);
        g.fill(x, y, x + 2, y + h, card.accent());
        g.outline(x, y, w, h, 0xFF2D3542);

        int hx = x + 6;
        int hy = y + 4;
        int iconAreaW = 0;
        if (!card.icons().isEmpty()) {
            var pose = g.pose();
            for (int i = 0; i < card.icons().size(); i++) {
                pose.pushMatrix();
                pose.translate(hx + i * 13, hy);
                pose.scale(0.75f, 0.75f);
                g.fakeItem(card.icons().get(i), 0, 0);
                pose.popMatrix();
            }
            iconAreaW = card.icons().size() * 13 + 3;
        }

        int titleW = Math.max(40, w - 10 - iconAreaW);
        List<FormattedCharSequence> titleWrapped = font.split(card.title(), titleW);
        int headerH = Math.max(card.icons().isEmpty() ? 10 : 13, titleWrapped.size() * 9 + 1);
        int ty = hy + Math.max(0, (headerH - titleWrapped.size() * 9) / 2);
        for (var line : titleWrapped) {
            g.text(font, line, hx + iconAreaW, ty, card.accent(), false);
            ty += 9;
        }

        int sepY = hy + headerH + 1;
        g.fill(x + 5, sepY, x + w - 4, sepY + 1, 0x33FFFFFF);

        int by = sepY + 2;
        int bodyW = Math.max(40, w - 10);
        for (int p = 0; p < card.paragraphs().size(); p++) {
            var para = card.paragraphs().get(p);
            for (var line : font.split(para.text(), bodyW)) {
                g.text(font, line, hx, by, para.color(), false);
                by += LINE_H;
            }
            if (p + 1 < card.paragraphs().size()) by += 3;
        }
    }

    private void drawComparatorTable(GuiGraphicsExtractor g, int x, int y, int w, int h,
                                     int mx, int my, List<Component> tipOut) {
        OritechTheme.inset(g, x, y, w, h);
        text.line(g, font, tr("accel.rs.table_header"), x + 5, y + 4, w - 10, OritechTheme.ORANGE_BRIGHT, false);
        g.fill(x + 3, y + 14, x + w - 3, y + 15, 0xFF39414D);

        int rowY = y + 16;
        int rowH = 9;
        for (var row : AcceleratorRedstoneGuide.LEVEL_TABLE) {
            boolean isTrigger = guide.usesSpeedTrigger() && row.level() == guide.triggerComparatorLevel();
            boolean isDirect = guide.usesSpeedTrigger()
                    && row.level() == guide.directComparatorLevel()
                    && row.level() != guide.triggerComparatorLevel();

            if (isTrigger) {
                g.fill(x + 2, rowY - 1, x + w - 2, rowY + rowH - 1, 0x554CE07A);
                g.fill(x + 2, rowY - 1, x + 4, rowY + rowH - 1, OritechTheme.STATUS_OK);
            } else if (isDirect) {
                g.fill(x + 2, rowY - 1, x + w - 2, rowY + rowH - 1, 0x33E5A93B);
            } else if ((row.level() & 1) == 0) {
                g.fill(x + 2, rowY - 1, x + w - 2, rowY + rowH - 1, 0x18FFFFFF);
            }

            String lvlText = String.format(Locale.ROOT, "%2d", row.level());
            String rangeText = row.openEnded()
                    ? ">" + (row.minSpeed() - 1)
                    : row.minSpeed() + "–" + row.maxSpeed();
            String drawRange = isTrigger ? rangeText + " ◀" : rangeText;

            int lvlCol = isTrigger ? OritechTheme.STATUS_OK : (isDirect ? OritechTheme.STATUS_WARN : OritechTheme.CYAN_BRIGHT);
            int valCol = isTrigger ? OritechTheme.TEXT_LIGHT : (isDirect ? OritechTheme.STATUS_WARN : OritechTheme.TEXT_MUTED);
            text.line(g, font, Component.literal(lvlText), x + 5, rowY, 18, lvlCol, false);
            text.line(g, font, Component.literal(drawRange), x + 23, rowY, w - 26, valCol, false);

            if (inRect(mx, my, x + 2, rowY - 1, w - 4, rowH)) {
                if (isTrigger) {
                    tipOut.add(tr("accel.rs.table_tip_trigger", row.level(), row.minSpeed() - 1)
                            .copy().withStyle(ChatFormatting.GREEN));
                } else if (isDirect) {
                    tipOut.add(tr("accel.rs.table_tip_early", row.level(), row.minSpeed(), guide.triggerComparatorLevel())
                            .copy().withStyle(ChatFormatting.GOLD));
                } else {
                    tipOut.add(tr("accel.rs.table_tip_row", row.level(), rangeText)
                            .copy().withStyle(ChatFormatting.GRAY));
                }
            }
            rowY += rowH;
        }
    }

    private static boolean inRect(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static ItemStack firstValidIcon(List<String> ids) {
        if (ids == null) return ItemStack.EMPTY;
        for (String id : ids) {
            ItemStack st = validIcon(id);
            if (!st.isEmpty()) return st;
        }
        return ItemStack.EMPTY;
    }

    private static ItemStack validIcon(String itemId) {
        if (itemId == null || itemId.isBlank()) return ItemStack.EMPTY;
        ItemStack st = AcceleratorTargetPickerScreen.resolveIcon(itemId);
        return (st.isEmpty() || st.is(Items.BARRIER)) ? ItemStack.EMPTY : st;
    }

    private static List<ItemStack> iconList(ItemStack... stacks) {
        var list = new ArrayList<ItemStack>(stacks.length);
        for (ItemStack st : stacks) {
            if (st != null && !st.isEmpty()) list.add(st);
        }
        return List.copyOf(list);
    }

    private Component coordShort(BlockPos cell) {
        if (cell == null) return Component.literal("—");
        return Component.literal("(" + (cell.getX() + 1) + ", " + (cell.getZ() + 1) + ")");
    }

    private String formatCoord(BlockPos cell) {
        if (cell == null) return "—";
        var anchorOpt = ProjectionController.lockedAnchorFor(true);
        if (anchorOpt.isPresent() && WB.layout.width() > 0) {
            var anchor = anchorOpt.get();
            BlockPos world = AcceleratorRedstoneGuide.toWorldPos(
                    cell, anchor.origin(), anchor.rotation(), WB.layout.width(), WB.layout.length());
            if (world != null) {
                return "[" + world.getX() + ", " + world.getY() + ", " + world.getZ() + "]";
            }
        }
        return "(" + (cell.getX() + 1) + ", " + (cell.getZ() + 1) + ")";
    }

    private static String formatRfShort(long rf) {
        if (rf >= 1_000_000_000L) return String.format(Locale.ROOT, "%.1fG", rf / 1_000_000_000.0);
        if (rf >= 1_000_000L) return String.format(Locale.ROOT, "%.1fM", rf / 1_000_000.0);
        if (rf >= 1_000L) return String.format(Locale.ROOT, "%.0fk", rf / 1_000.0);
        return Long.toString(rf);
    }
}
