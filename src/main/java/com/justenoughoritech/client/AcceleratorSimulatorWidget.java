package com.justenoughoritech.client;

import com.justenoughoritech.accel.AcceleratorConfig;
import com.justenoughoritech.accel.AcceleratorDesigner;
import com.justenoughoritech.accel.AcceleratorLayout;
import com.justenoughoritech.accel.AcceleratorOrientationSolver;
import com.justenoughoritech.accel.AcceleratorParts;
import com.justenoughoritech.accel.AcceleratorRedstoneGuide;
import com.justenoughoritech.accel.AcceleratorSimulation;
import com.justenoughoritech.compat.jei.JEIPlugin;
import com.justenoughoritech.client.AcceleratorTour.Point;
import com.justenoughoritech.printer.AcceleratorWorldScanner;
import com.justenoughoritech.printer.BlueprintData;
import com.justenoughoritech.printer.OpenBlueprintBenchRequest;
import com.justenoughoritech.printer.PrinterContent;
import com.justenoughoritech.printer.PrinterLayout;
import com.justenoughoritech.sim.ReactorLayout;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.gui.widgets.IRecipeWidget;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.navigation.ScreenPosition;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.justenoughoritech.client.SimulatorFrame.*;
import static com.justenoughoritech.client.SimulatorWidget.tr;

/**
 * Interactive JEI Particle Accelerator Simulator widget (3-column layout matching {@link SimulatorWidget}):
 * Left: pan/zoom 2D vector track editor & part palette;
 * Center: tall, spacious 3D Accelerator scene with studio-shaded blocks, beam overlay, and Auto-Design button;
 * Right: clickable scrollable Target Picker button, simulation controls, and Telemetry Summary / Material list.
 */
public final class AcceleratorSimulatorWidget implements IRecipeWidget {
    public enum UiMode { SIMPLE, ADVANCED }

    private static final int LEFT_X = 6, LEFT_W = 120, CENTER_X = 130, CENTER_W = 158;
    private static final int RIGHT_X = 292, RIGHT_W = 128;
    private static final int CANVAS_X = LEFT_X + 4, CANVAS_Y = TOOL_Y + BUTTON_H + 2, CANVAS_W = 112, CANVAS_H = 99;
    private static final int PALETTE_X = CANVAS_X, PALETTE_Y = 174, PALETTE_BTN = 18;
    private static final int PREVIEW_X = CENTER_X + 4, PREVIEW_Y = CANVAS_Y, PREVIEW_W = CENTER_W - 8, PREVIEW_H = 123;
    private static final int POI_Y = 186, POI_H = BUTTON_H;
    private static final int TARGET_X = RIGHT_X + 4, TARGET_Y = TOOL_Y, TARGET_W = RIGHT_W - 8, TARGET_H = 19;
    private static final int REPORT_X = TARGET_X, REPORT_Y = 100, REPORT_W = TARGET_W, REPORT_H = 122;
    private static final int LIST_ROWS = 7, DETAIL_TOP = 33, DETAIL_STEP = 11;

    // Simple Mode (default) — 2 spacious panels inside the same 516x232 JEI frame
    private static final int SIMPLE_LEFT_X = 6, SIMPLE_SUB_Y = 27, SIMPLE_LEFT_W = 272, SIMPLE_SUB_H = 199;
    private static final int SIMPLE_PREVIEW_X = 10, SIMPLE_PREVIEW_Y = 45, SIMPLE_PREVIEW_W = 264, SIMPLE_PREVIEW_H = 157;
    private static final int SIMPLE_RIGHT_X = 282, SIMPLE_RIGHT_W = 228;
    private static final int SIMPLE_TARGET_X = 288, SIMPLE_TARGET_Y = 32, SIMPLE_TARGET_W = 216, SIMPLE_TARGET_H = 19;
    private static final int SIMPLE_FORMULA_X = 288, SIMPLE_FORMULA_Y = 54, SIMPLE_FORMULA_W = 216, SIMPLE_FORMULA_H = 24;
    private static final int SIMPLE_REPORT_X = 288, SIMPLE_REPORT_Y = 101, SIMPLE_REPORT_W = 216, SIMPLE_REPORT_H = 84;
    private static final int SIMPLE_LIST_ROWS = 8, PARTS_Y = 50, PARTS_H = 151;
    private static Viewport partsDrag;
    private final AcceleratorTour tour = new AcceleratorTour();
    private boolean optionsOpen;
    private Point hoveredPoint;
    private final List<MapTag> mapTags = new ArrayList<>(4);

    private record MapTag(Point point, int x, int y, int width, int height) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + width && my >= y && my < y + height;
        }
    }

    private Point mapHit(double x, double y) {
        if (!tour.showLabels) return null;
        for (var tag : mapTags.reversed()) {
            if (tag.contains(x, y)) return tag.point();
        }
        return null;
    }

    private static final AcceleratorWorkbench WB = AcceleratorWorkbench.INSTANCE;

    public static UiMode uiMode() {
        return ClientPreferences.INSTANCE.acceleratorUiMode();
    }

    public static void setUiMode(UiMode mode) {
        if (mode != null) ClientPreferences.INSTANCE.setAcceleratorUiMode(mode);
    }

    private static boolean isSimple() {
        return uiMode() == UiMode.SIMPLE;
    }

    private record FormulaSlot(int x, int y, int w, int h, ItemStack stack, String badge,
                               int badgeColor, Component roleTip, boolean clickable, boolean highlight) {
        Point point() {
            if (!badge.isEmpty()) return Point.valueOf(badge);
            return WB.goalMode.isCollisionGoal() ? Point.X : Point.SW;
        }

        boolean at(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private static Viewport viewport;
    private static Viewport previewDrag;
    private static int previewDragButton = -1;
    private static Viewport panDrag;
    private static Viewport paintDrag;
    private static int paintDragButton = -1;

    private final float scale;
    private final TextViewport textViewport = new TextViewport();
    private final SimulatorFrame frame = new SimulatorFrame(textViewport);
    private boolean showMaterials;
    private int previewRevision = -1;
    private List<ReactorLayout.Placement> cachedPlacements = List.of();
    private Map<Long, Map<String, String>> cachedSolved = Map.of();
    private List<float[]> cachedBeamSegments = List.of();
    private AcceleratorRedstoneGuide.Guide cachedGuide;
    private AcceleratorSimulation.Result cachedGuideSim;
    private int cachedGuideTarget = -1;
    private AcceleratorSimulation.InjectionMode cachedGuideMode;
    private Component cardStatus;
    private boolean cardStatusError;

    private record Viewport(Screen screen, AcceleratorSimulatorWidget widget, ScreenRectangle clip,
                            float left, float top, float scaleX, float scaleY) {
        boolean contains(Screen screen, double x, double y) {
            return this.screen == screen && clip != null && scaleX > 0 && scaleY > 0
                    && clip.containsPoint((int) Math.floor(x), (int) Math.floor(y));
        }

        double x(double mouseX) { return (mouseX - left) / scaleX; }
        double y(double mouseY) { return (mouseY - top) / scaleY; }
    }

    public AcceleratorSimulatorWidget() { this(displayScale()); }
    AcceleratorSimulatorWidget(float scale) { this.scale = scale; }

    private static float displayScale() {
        var window = Minecraft.getInstance().getWindow();
        return Math.min(1f, Math.min(Math.max(1, window.getGuiScaledWidth() - 100) / (float) W,
                Math.max(1, window.getGuiScaledHeight() - 112) / (float) H));
    }

    public static int displayWidth() { return (int) Math.ceil(W * displayScale()); }
    public static int displayHeight() { return (int) Math.ceil(H * displayScale()); }
    @Override public ScreenPosition getPosition() { return new ScreenPosition(0, 0); }

    @Override
    public void drawWidget(GuiGraphicsExtractor graphics, double mouseX, double mouseY) {
        WB.ensureInitialized();
        WB.refreshServerState();
        var pose = graphics.pose();
        pose.pushMatrix();
        pose.scale(scale);
        try {
            graphics.enableScissor(0, 0, W, H);
            try {
                viewport = new Viewport(Minecraft.getInstance().screen, this, graphics.peekScissorStack(),
                        pose.m20(), pose.m21(), pose.m00(), pose.m11());
                refreshCaches();
                double x = mouseX / scale, y = mouseY / scale;
                hoveredPoint = inCanvas(x, y) ? mapHit(x, y) : tour.hit(x, y);
                mapTags.clear();
                tour.animate();
                if (isSimple()) {
                    var slots = showMaterials ? List.<FormulaSlot>of() : resolveFormulaSlots();
                    for (var slot : slots) {
                        if (slot.at(x, y)) hoveredPoint = slot.point();
                    }
                    drawSimplePanels(graphics);
                    for (var b : simpleButtons()) b.draw(graphics, textViewport, mouseX / scale, mouseY / scale);
                    if (!showMaterials) {
                        drawTargetPickerOverlay(graphics, SIMPLE_TARGET_X, SIMPLE_TARGET_Y, SIMPLE_TARGET_W, SIMPLE_TARGET_H);
                        drawSimpleFormulaStrip(graphics, x, y, slots);
                    }
                } else {
                    drawPanels(graphics);
                    for (var b : buttons()) b.draw(graphics, textViewport, mouseX / scale, mouseY / scale);
                    drawPaletteIcons(graphics);
                    drawTargetPickerOverlay(graphics, TARGET_X, TARGET_Y, TARGET_W, TARGET_H);
                }
            } finally {
                graphics.disableScissor();
            }
        } finally {
            pose.popMatrix();
        }
    }

    private void refreshCaches() {
        boolean layoutChanged = previewRevision != WB.revision();
        if (layoutChanged) {
            previewRevision = WB.revision();
            int maxDist = ClientRuntimeConfig.acceleratorConfig().maxGateDist();
            cachedPlacements = WB.layout.placements(Rotation.NONE, Mirror.NONE, maxDist);
            cachedSolved = WB.layout.solvedPropertiesMap(maxDist);
            cachedBeamSegments = buildBeamSegments(WB.layout, cachedSolved, maxDist);
        }
        int curTarget = WB.effectiveTargetSpeed();
        if (layoutChanged || cachedGuide == null || cachedGuideSim != WB.simulation
                || cachedGuideTarget != curTarget || cachedGuideMode != WB.injectionMode) {
            cachedGuideSim = WB.simulation;
            cachedGuideTarget = curTarget;
            cachedGuideMode = WB.injectionMode;
            cachedGuide = AcceleratorRedstoneGuide.analyze(
                    WB.layout, WB.simulation, WB.injectionMode, curTarget,
                    WB.goalMode.isCollisionGoal(),
                    ClientRuntimeConfig.acceleratorConfig());
            optionsOpen = false;
            tour.refresh(cachedGuide, AssemblyPreview.computeOccupiedBounds(cachedPlacements,
                    WB.layout.width(), WB.layout.length()));
        }
    }

    private static List<float[]> buildBeamSegments(AcceleratorLayout layout,
                                                   Map<Long, Map<String, String>> solved,
                                                   int maxDist) {
        int w = layout.width(), l = layout.length();
        int scanRange = Math.max(2, maxDist <= 0 ? 10 : maxDist);
        var segments = new ArrayList<float[]>();
        for (int z = 0; z < l; z++) {
            for (int x = 0; x < w; x++) {
                var k = layout.get(x, z);
                if (!k.isTrackGate()) continue;
                var props = solved.getOrDefault(AcceleratorLayout.pack(x, z), Map.of());
                Direction f = AcceleratorOrientationSolver.parseDirection(props.get("facing"), Direction.NORTH);
                List<int[]> rays = new ArrayList<>(3);
                if (k == AcceleratorParts.Kind.MOTOR || k == AcceleratorParts.Kind.SENSOR) {
                    Direction cw = f.getClockWise();
                    Direction ccw = f.getCounterClockWise();
                    rays.add(new int[]{ cw.getStepX(), cw.getStepZ() });
                    rays.add(new int[]{ ccw.getStepX(), ccw.getStepZ() });
                } else {
                    String bent = props.getOrDefault("bent", "0");
                    if ("1".equals(bent) || "2".equals(bent)) {
                        int[][] pair = bentRays(f, "1".equals(bent));
                        rays.add(pair[0]);
                        rays.add(pair[1]);
                        if (k == AcceleratorParts.Kind.SWITCH_RING) {
                            rays.add(new int[]{ f.getStepX(), f.getStepZ() });
                        }
                    } else {
                        rays.add(new int[]{ f.getStepX(), f.getStepZ() });
                        rays.add(new int[]{ -f.getStepX(), -f.getStepZ() });
                    }
                }
                for (int[] ray : rays) {
                    int dx = ray[0], dz = ray[1];
                    double stepLen = Math.hypot(dx, dz);
                    for (int step = 1; (int) (step * stepLen) <= scanRange; step++) {
                        int nx = x + dx * step;
                        int nz = z + dz * step;
                        if (nx < 0 || nx >= w || nz < 0 || nz >= l) break;
                        if (layout.get(nx, nz).isTrackGate()) {
                            if (x < nx || (x == nx && z < nz)) {
                                segments.add(new float[]{ x + 0.5f, z + 0.5f, nx + 0.5f, nz + 0.5f });
                            }
                            break;
                        }
                    }
                }
            }
        }
        return segments;
    }

    private static int[][] bentRays(Direction facing, boolean bent1) {
        return switch (facing) {
            case EAST -> bent1 ? new int[][]{ { -1, 0 }, { 1, 1 } } : new int[][]{ { -1, 0 }, { 1, -1 } };
            case WEST -> bent1 ? new int[][]{ { 1, 0 }, { -1, -1 } } : new int[][]{ { 1, 0 }, { -1, 1 } };
            case SOUTH -> bent1 ? new int[][]{ { 0, -1 }, { -1, 1 } } : new int[][]{ { 0, -1 }, { 1, 1 } };
            case NORTH -> bent1 ? new int[][]{ { 0, 1 }, { 1, -1 } } : new int[][]{ { 0, 1 }, { -1, -1 } };
            default -> new int[][]{ { 1, 0 }, { -1, 0 } };
        };
    }

    static void clearViewport(ScreenEvent.Render.Pre event) {
        viewport = null;
        if (partsDrag != null && partsDrag.screen() != event.getScreen()) partsDrag = null;
        if (previewDrag != null && previewDrag.screen() != event.getScreen()) {
            previewDrag = null;
            previewDragButton = -1;
        }
        if (panDrag != null && panDrag.screen() != event.getScreen()) panDrag = null;
        if (paintDrag != null && paintDrag.screen() != event.getScreen()) {
            paintDrag = null;
            paintDragButton = -1;
        }
    }

    static void handlePress(ScreenEvent.MouseButtonPressed.Pre event) {
        var view = viewport;
        if (view == null || !view.contains(event.getScreen(), event.getMouseX(), event.getMouseY())) return;
        double x = view.x(event.getMouseX()), y = view.y(event.getMouseY());
        int btn = event.getButton();
        var mc = Minecraft.getInstance();
        if (inCanvas(x, y)) {
            // Ctrl+LMB or Alt+LMB on 2D minimap jumps 3D camera straight to that block!
            if (btn == 0 && (mc.hasControlDown() || mc.hasAltDown())) {
                int[] cell = view.widget().canvasCell(x, y);
                if (cell != null) {
                    view.widget().tour.manualCamera();
                    WB.focusPreviewOn(cell[0], cell[1], Math.max(2.6f, WB.previewZoom));
                }
                event.setCanceled(true);
                return;
            }
            if (btn == 0) {
                Point point = view.widget().mapHit(x, y);
                if (point != null) {
                    view.widget().tour.moveTo(point);
                    event.setCanceled(true);
                    return;
                }
            }
            if (btn == 2) {
                int[] cell = view.widget().canvasCell(x, y);
                if (cell != null) {
                    var picked = WB.layout.get(cell[0], cell[1]);
                    if (picked != AcceleratorParts.Kind.EMPTY) {
                        WB.selectedPart = picked;
                    } else {
                        panDrag = view;
                    }
                } else {
                    panDrag = view;
                }
                event.setCanceled(true);
                return;
            }
            if (btn == 0 || btn == 1) {
                WB.pushUndo();
                paintDrag = view;
                paintDragButton = btn;
                view.widget().applyPaintAt(x, y, btn);
                event.setCanceled(true);
                return;
            }
        }
        if ((btn == 0 || btn == 2) && inPreview(x, y)) {
            var tour = view.widget().tour;
            var point = tour.hit(x, y);
            if (btn == 0 && point != null && !mc.hasShiftDown()) {
                tour.moveTo(point);
                event.setCanceled(true);
                return;
            }
            tour.manualCamera();
            previewDrag = view;
            previewDragButton = btn;
            event.setCanceled(true);
            return;
        }
        if (view.widget().showMaterials && btn == 0 && inReport(x, y)
                && x >= (isSimple() ? 496 : REPORT_X + REPORT_W - 8)) {
            partsDrag = view;
            view.widget().dragParts(y);
            event.setCanceled(true);
            return;
        }
        if (view.widget().click(x, y, btn)) event.setCanceled(true);
    }

    static void handleRelease(ScreenEvent.MouseButtonReleased.Pre event) {
        boolean handled = false;
        if (partsDrag != null && event.getButton() == 0) {
            handled = partsDrag.screen() == event.getScreen();
            partsDrag = null;
        }
        if (paintDrag != null && event.getButton() == paintDragButton) {
            if (paintDrag.screen() == event.getScreen()) handled = true;
            paintDrag = null;
            paintDragButton = -1;
        }
        if (panDrag != null && event.getButton() == 2) {
            if (panDrag.screen() == event.getScreen()) handled = true;
            panDrag = null;
        }
        if (previewDrag != null && event.getButton() == previewDragButton) {
            if (previewDrag.screen() == event.getScreen()) handled = true;
            previewDrag = null;
            previewDragButton = -1;
        }
        if (handled) event.setCanceled(true);
    }

    static void handleDrag(ScreenEvent.MouseDragged.Pre event) {
        if (partsDrag != null && partsDrag.screen() == event.getScreen() && event.getMouseButton() == 0) {
            partsDrag.widget().dragParts(partsDrag.y(event.getMouseY()));
            event.setCanceled(true);
            return;
        }
        if (paintDrag != null && paintDrag.screen() == event.getScreen() && event.getMouseButton() == paintDragButton) {
            paintDrag.widget().applyPaintAt(paintDrag.x(event.getMouseX()), paintDrag.y(event.getMouseY()), paintDragButton);
            event.setCanceled(true);
            return;
        }
        if (panDrag != null && panDrag.screen() == event.getScreen() && event.getMouseButton() == 2) {
            float cellPx = panDrag.widget().cellPixelSize();
            if (cellPx > 0.5f) {
                WB.panX -= (float) (event.getDragX() / (panDrag.scaleX() * cellPx));
                WB.panZ -= (float) (event.getDragY() / (panDrag.scaleY() * cellPx));
            }
            event.setCanceled(true);
            return;
        }
        if (previewDrag != null && previewDrag.screen() == event.getScreen() && event.getMouseButton() == previewDragButton) {
            boolean rotate = previewDragButton == 2 || Minecraft.getInstance().hasShiftDown();
            if (rotate) {
                AssemblyPreview.orbit(WB.previewOrientation, event.getDragX(), event.getDragY());
            } else {
                var w = previewDrag.widget();
                int vpW = Math.max(8, Math.round(((isSimple() ? SIMPLE_PREVIEW_W : PREVIEW_W) - 2) * previewDrag.scaleX()));
                int vpH = Math.max(8, Math.round(((isSimple() ? SIMPLE_PREVIEW_H : PREVIEW_H) - 2) * previewDrag.scaleY()));
                float pxPerBlk = AssemblyPreview.computeAcceleratorScale(
                        w.cachedPlacements, WB.previewOrientation, WB.previewZoom, vpW, vpH);
                int[] b = AssemblyPreview.computeOccupiedBounds(w.cachedPlacements, WB.layout.width(), WB.layout.length());
                float halfW = Math.max(1f, (b[1] - b[0]) * 0.5f);
                float halfL = Math.max(1f, (b[3] - b[2]) * 0.5f);
                float[] pan = { WB.previewPanX, WB.previewPanZ };
                AssemblyPreview.panAcceleratorPlane(WB.previewOrientation,
                        event.getDragX(), event.getDragY(), pxPerBlk, pan, halfW, halfL);
                WB.previewPanX = pan[0];
                WB.previewPanZ = pan[1];
            }
            event.setCanceled(true);
        }
    }

    static void handleScroll(ScreenEvent.MouseScrolled.Pre event) {
        var view = viewport;
        if (view != null && view.contains(event.getScreen(), event.getMouseX(), event.getMouseY())
                && view.widget().scroll(view.x(event.getMouseX()), view.y(event.getMouseY()),
                event.getScrollDeltaY())) {
            event.setCanceled(true);
        }
    }

    static void handleKey(ScreenEvent.KeyPressed.Pre event) {
        var view = viewport;
        if (view == null || view.screen() != event.getScreen()) return;
        if (event.getScreen().getFocused() instanceof EditBox || WB.designing()) return;
        var key = event.getKeyEvent();
        if (!(key.hasControlDownWithQuirk() || key.hasControlDown()) || key.hasAltDown()) return;
        if (key.key() == GLFW.GLFW_KEY_Z) {
            if (key.hasShiftDown()) WB.redo();
            else WB.undo();
            event.setCanceled(true);
        } else if (key.key() == GLFW.GLFW_KEY_Y && !key.hasShiftDown()) {
            WB.redo();
            event.setCanceled(true);
        }
    }

    /** Programmatic helper for automated screenshots & video walkthroughs. */
    public static void toggleMaterialsView(boolean materials) {
        var view = viewport;
        if (view != null) view.widget().showMaterials = materials;
    }

    /** Returns scaled screen-space coordinates of a logical widget point (for demo cursor animation). */
    public static double[] screenPoint(double logicalX, double logicalY) {
        var view = viewport;
        if (view == null) return null;
        return new double[]{ view.left() + logicalX * view.scaleX(), view.top() + logicalY * view.scaleY() };
    }

    private float cellPixelSize() {
        float base = Math.min((CANVAS_W - 6f) / Math.max(1, WB.layout.width()),
                (CANVAS_H - 6f) / Math.max(1, WB.layout.length()));
        return Math.clamp(base * WB.gridZoom, 2.0f, 22.0f);
    }

    private int[] canvasCell(double mx, double my) {
        float cellPx = cellPixelSize();
        float totalW = WB.layout.width() * cellPx;
        float totalH = WB.layout.length() * cellPx;
        float ox = CANVAS_X + (CANVAS_W - totalW) / 2f - WB.panX * cellPx;
        float oz = CANVAS_Y + (CANVAS_H - totalH) / 2f - WB.panZ * cellPx;
        int cx = (int) Math.floor((mx - ox) / cellPx);
        int cz = (int) Math.floor((my - oz) / cellPx);
        if (cx < 0 || cx >= WB.layout.width() || cz < 0 || cz >= WB.layout.length()) return null;
        return new int[]{ cx, cz };
    }

    private void applyPaintAt(double mx, double my, int button) {
        int[] cell = canvasCell(mx, my);
        if (cell == null) return;
        AcceleratorParts.Kind target = button == 1 ? AcceleratorParts.Kind.EMPTY : WB.selectedPart;
        if (WB.layout.get(cell[0], cell[1]) != target) {
            WB.paint(cell[0], cell[1], target);
        }
    }

    private ClientRuntimeConfig.Compatibility drawHeader(GuiGraphicsExtractor g) {
        var compat = ClientRuntimeConfig.acceleratorCompatibility();
        frame.header(g, Component.translatable("jei.just_enough_oritech.accelerator.title"), compat,
                issueText(ClientRuntimeConfig.acceleratorRuntimeIssue()));
        return compat;
    }

    private void drawPanels(GuiGraphicsExtractor g) {
        var compat = drawHeader(g);
        Component bend = tr("accel.bend_mode_short",
                ClientRuntimeConfig.acceleratorConfig().bendTripleMin() ? "3·min+max" : "a+b",
                ClientRuntimeConfig.acceleratorConfig().maxGateDist());
        int bendWidth = Math.min(184, Minecraft.getInstance().font.width(bend));
        int bendX = TARGET_X + TARGET_W - bendWidth;
        text(g, CANVAS_X, 28, bendX - CANVAS_X - 6, sizeSummary(), OritechTheme.TEXT_DARK);
        text(g, bendX, 28, bendWidth, bend, OritechTheme.TEXT_DARK_MUTED);
        OritechTheme.subPanel(g, LEFT_X, PANEL_Y, LEFT_W, PANEL_H);
        OritechTheme.subPanel(g, CENTER_X, PANEL_Y, CENTER_W, PANEL_H);
        OritechTheme.subPanel(g, RIGHT_X, PANEL_Y, RIGHT_W, PANEL_H);
        drawCanvas(g);
        drawCenterScene(g);
        drawRightPanel(g, compat);
        frame.blueprint(g, true, WB.blueprintName, isCreative(), countPlayerPaper(),
                cardStatus, cardStatusError, WB.layout.validationErrors());
    }

    private Component sizeSummary() {
        return tr("accel.size_summary", WB.layout.width(), WB.layout.length(),
                WB.layout.count(AcceleratorParts.Kind.MOTOR), WB.layout.totalBlocks());
    }

    private void drawSimplePanels(GuiGraphicsExtractor g) {
        var compat = drawHeader(g);
        OritechTheme.subPanel(g, SIMPLE_LEFT_X, SIMPLE_SUB_Y, SIMPLE_LEFT_W, SIMPLE_SUB_H);
        OritechTheme.subPanel(g, SIMPLE_RIGHT_X, SIMPLE_SUB_Y, SIMPLE_RIGHT_W, SIMPLE_SUB_H);

        // Left panoramic 3D subpanel
        text(g, SIMPLE_LEFT_X + 6, 33, 205, sizeSummary(), OritechTheme.TEXT_DARK);
        drawPreviewBox(g, SIMPLE_PREVIEW_X, SIMPLE_PREVIEW_Y, SIMPLE_PREVIEW_W, SIMPLE_PREVIEW_H, true);

        text(g, 12, 210, 192, tr(tour.showLabels ? "accel.astra.hint" : "accel.preview_hud_hint"),
                OritechTheme.TEXT_DARK_MUTED);
        if (showMaterials) {
            drawParts(g);
        } else {
            OritechTheme.inset(g, SIMPLE_REPORT_X, SIMPLE_REPORT_Y, SIMPLE_REPORT_W, SIMPLE_REPORT_H);
            if (!optionsOpen || !ClientRuntimeConfig.isAcceleratorUsable() || WB.designing()) {
                drawSimpleSummary(g, compat);
            }
        }
    }

    private List<FormulaSlot> resolveFormulaSlots() {
        var slots = new ArrayList<FormulaSlot>(3);
        long cycleStep = System.currentTimeMillis() / 1500L;
        if (WB.goalMode == AcceleratorDesigner.GoalMode.COLLISION_RECIPE && WB.selectedRecipe() != null) {
            var r = WB.selectedRecipe();
            ItemStack inA = cyclingIcon(r.inputAIds(), cycleStep);
            ItemStack inB = cyclingIcon(r.inputBIds(), cycleStep);
            ItemStack out = AcceleratorTargetPickerScreen.resolveIcon(r.outputId());
            slots.add(new FormulaSlot(292, 57, 18, 18, inA, "C1", 0xFFFF8A66,
                    inputTip("C1"), !inA.isEmpty(), false));
            slots.add(new FormulaSlot(334, 57, 18, 18, inB, "C2", 0xFFFFC46B,
                    inputTip("C2"), !inB.isEmpty(), false));
            slots.add(new FormulaSlot(379, 57, 18, 18, out, "", OritechTheme.ORANGE_BRIGHT,
                    tr("accel.simple.slot_out_tip"), !out.isEmpty(), true));
        } else if (WB.goalMode == AcceleratorDesigner.GoalMode.END_PORTAL
                || WB.goalMode == AcceleratorDesigner.GoalMode.NETHER_PORTAL) {
            ItemStack inA = cyclingIcon(WB.goalMode.fixedInputAIds(), cycleStep);
            ItemStack inB = cyclingIcon(WB.goalMode.fixedInputBIds(), cycleStep);
            ItemStack out = AcceleratorTargetPickerScreen.resolveIcon(
                    WB.goalMode == AcceleratorDesigner.GoalMode.END_PORTAL
                            ? "minecraft:end_portal_frame" : "minecraft:obsidian");
            slots.add(new FormulaSlot(292, 57, 18, 18, inA, "C1", 0xFFFF8A66,
                    inputTip("C1"), !inA.isEmpty(), false));
            slots.add(new FormulaSlot(334, 57, 18, 18, inB, "C2", 0xFFFFC46B,
                    inputTip("C2"), !inB.isEmpty(), false));
            slots.add(new FormulaSlot(379, 57, 18, 18, out, "", OritechTheme.ORANGE_BRIGHT,
                    tr("accel.simple.slot_out_tip"), false, true));
        } else if (WB.goalMode == AcceleratorDesigner.GoalMode.BLACK_HOLE) {
            ItemStack any = new ItemStack(Items.COBBLESTONE);
            ItemStack portal = new ItemStack(Items.OBSIDIAN);
            String bhId = BuiltInRegistries.ITEM.containsKey(Identifier.parse("oritech:black_hole_block"))
                    ? "oritech:black_hole_block" : "minecraft:ender_eye";
            ItemStack bh = AcceleratorTargetPickerScreen.resolveIcon(bhId);
            slots.add(new FormulaSlot(292, 57, 18, 18, any, "C1", 0xFFFF8A66,
                    inputTip("C1"), false, false));
            slots.add(new FormulaSlot(334, 57, 18, 18, portal, "SW", 0xFFFF7AA8,
                    tr("accel.simple.slot_portal_tip"), false, false));
            slots.add(new FormulaSlot(379, 57, 18, 18, bh, "", OritechTheme.ORANGE_BRIGHT,
                    tr("accel.simple.slot_out_tip"), false, true));
        } else {
            ItemStack any = new ItemStack(Items.COBBLESTONE);
            ItemStack sensor = AcceleratorTargetPickerScreen.resolveIcon(AcceleratorParts.SENSOR_BLOCK);
            slots.add(new FormulaSlot(292, 57, 18, 18, any, "C1", 0xFFFF8A66,
                    inputTip("C1"), false, false));
            slots.add(new FormulaSlot(336, 57, 18, 18, sensor, "", OritechTheme.ORANGE_BRIGHT,
                    tr("accel.simple.slot_out_tip"), false, true));
        }
        return slots;
    }

    private Component inputTip(String controller) {
        return tr(WB.layout.hasRedstone() ? "accel.astra.input" : "accel.astra.input_manual", controller);
    }

    private static ItemStack cyclingIcon(List<String> ids, long cycleStep) {
        if (ids == null || ids.isEmpty()) return ItemStack.EMPTY;
        int idx = (int) Math.floorMod(cycleStep, ids.size());
        return AcceleratorTargetPickerScreen.resolveIcon(ids.get(idx));
    }

    private void drawSimpleFormulaStrip(GuiGraphicsExtractor g, double mx, double my, List<FormulaSlot> slots) {
        OritechTheme.inset(g, SIMPLE_FORMULA_X, SIMPLE_FORMULA_Y, SIMPLE_FORMULA_W, SIMPLE_FORMULA_H);
        for (var s : slots) {
            boolean hovered = s.at(mx, my) || s.point() == (hoveredPoint != null ? hoveredPoint : tour.focused());
            int bg = s.highlight() ? 0xFF1F2630 : 0xFF181D24;
            int border = hovered ? OritechTheme.CYAN_BRIGHT
                    : (s.highlight() ? OritechTheme.ORANGE_BRIGHT : 0xFF3A4452);
            g.fill(s.x(), s.y(), s.x() + s.w(), s.y() + s.h(), bg);
            g.outline(s.x(), s.y(), s.w(), s.h(), border);
            if (!s.stack().isEmpty()) {
                g.fakeItem(s.stack(), s.x() + 1, s.y() + 1);
            }
            if (!s.badge().isEmpty()) {
                text(g, s.x() + s.w() + 2, 62, 13, Component.literal(s.badge()), s.badgeColor());
            }
        }

        if (slots.size() == 3) {
            String op = WB.goalMode.isCollisionGoal() ? "+" : "→";
            text(g, 325, 62, 8, Component.literal(op), OritechTheme.TEXT_MUTED);
            text(g, 368, 62, 10, Component.literal("→"), OritechTheme.ORANGE_BRIGHT);
        } else {
            text(g, 325, 62, 10, Component.literal("→"), OritechTheme.ORANGE_BRIGHT);
        }
        if (tour.guiding() && tour.current().point() != null) {
            text(g, 404, 62, 95, Component.literal(tour.current().point().name()), tour.current().point().color);
        } else {
            text(g, 404, 62, 95, tr("accel.astra.inputs"), OritechTheme.TEXT_MUTED);
        }
    }

    private void drawSimpleSummary(GuiGraphicsExtractor g, ClientRuntimeConfig.Compatibility compat) {
        int x = SIMPLE_REPORT_X + 5;
        int w = SIMPLE_REPORT_W - 10;
        if (compat == ClientRuntimeConfig.Compatibility.WAITING || WB.designing()) {
            paragraph(g, x, 110, w, 4, tr(WB.designing() ? "accel.simple.designing" : "waiting"), OritechTheme.TEXT_MUTED);
            return;
        }
        if (compat == ClientRuntimeConfig.Compatibility.INCOMPATIBLE) {
            paragraph(g, x, 108, w, 3, issueText(ClientRuntimeConfig.acceleratorRuntimeIssue()), OritechTheme.STATUS_ALERT);
            paragraph(g, x, 148, w, 3, tr("install", ClientRuntimeConfig.latestCompatible()), OritechTheme.STATUS_ALERT);
            return;
        }
        var sim = WB.simulation;
        if (sim == null) {
            paragraph(g, x, 110, w, 4, tr("accel.astra.no_layout"), OritechTheme.STATUS_WARN);
            return;
        }
        if (tour.guiding()) {
            text(g, x, 107, w, tr("accel.astra.step", tour.index() + 1, tour.count()), OritechTheme.CYAN_BRIGHT);
            paragraph(g, x, 121, w, 4, tour.current().text(), OritechTheme.TEXT_LIGHT);
            return;
        }

        drawGoalMeter(g, x, 106, w, true);
        boolean reached = targetReached();
        boolean overload = cachedGuide.singleTickMotorOverload();
        text(g, x, 139, w, tr("accel.astra.run", String.format(Locale.ROOT, "%.1f", sim.secondsElapsed()),
                formatRf(sim.totalMotorRf())), OritechTheme.TEXT_LIGHT);
        Component detail = tr("accel.astra.peak", formatRf(sim.peakMotorRfPerTick()));
        if (overload) {
            detail = tr("accel.simple.rf_overload", formatRfShort(sim.peakMotorRfPerTick()),
                    formatRfShort(cachedGuide.motorBufferCapacity()));
        } else if (!reached) {
            detail = switch (sim.status()) {
                case DERAILED_FAST, DERAILED_NO_GATE -> tr("accel.astra.derail");
                case STALLED_NO_MOTORS -> tr("accel.status.stalled");
                case TIMEOUT -> tr("accel.status.timeout", sim.peakSpeed());
                default -> tr("accel.astra.retry");
            };
        } else if (WB.goalMode == AcceleratorDesigner.GoalMode.BLACK_HOLE) {
            detail = tr("accel.astra.blast");
        } else if (WB.goalMode == AcceleratorDesigner.GoalMode.END_PORTAL
                || WB.goalMode == AcceleratorDesigner.GoalMode.NETHER_PORTAL) {
            detail = tr("accel.astra.conversion");
        }
        text(g, x, 152, w, detail, overload || !reached ? OritechTheme.STATUS_ALERT : OritechTheme.TEXT_MUTED);
    }

    private Component detailedOutcome() {
        var sim = WB.simulation;
        int target = WB.effectiveTargetSpeed();
        boolean ok = sim.isSuccess(target);
        return switch (sim.status()) {
            case COLLIDED -> ok
                    ? tr("accel.status.collided_ok", sim.collisionEnergy())
                    : tr("accel.status.collided_low", sim.collisionEnergy(), target);
            case EJECTED_AT_TARGET -> tr("accel.status.ejected", sim.peakSpeed());
            case TARGET_REACHED -> tr("accel.status.reached", sim.peakSpeed());
            case DERAILED_FAST -> tr("accel.status.derailed_fast", sim.peakSpeed(),
                    String.format(Locale.ROOT, "%.1f", sim.failedBendDist()),
                    String.format(Locale.ROOT, "%.1f", sim.requiredBendDist()));
            case DERAILED_NO_GATE -> tr("accel.status.derailed_gap", sim.peakSpeed());
            case STALLED_NO_MOTORS -> tr("accel.status.stalled");
            case TIMEOUT -> tr("accel.status.timeout", sim.peakSpeed());
            case INVALID_NO_CONTROLLER -> tr("accel.need_controller");
            case INVALID_NO_ENTRY_RING -> tr("accel.need_entry_ring");
        };
    }

    private void drawGoalMeter(GuiGraphicsExtractor g, int x, int top, int w, boolean simple) {
        var sim = WB.simulation;
        boolean collision = WB.goalMode.isCollisionGoal();
        int target = WB.effectiveTargetSpeed();
        long value = collision ? sim.collisionEnergy() : sim.peakSpeed();
        boolean reached = targetReached();
        boolean overload = cachedGuide.singleTickMotorOverload();
        boolean partial = WB.lastDesignResult != null && !WB.lastDesignResult.exactConstraintsMet();
        boolean feed = sim.motorBufferExceeded();
        String key = "ready";
        int color = OritechTheme.STATUS_OK;
        if (overload || !reached) {
            key = overload ? "overload" : "missed";
            color = OritechTheme.STATUS_ALERT;
        } else if (partial || feed) {
            key = partial ? "partial" : "feed";
            color = OritechTheme.STATUS_WARN;
        }
        Component status = tr("accel.astra." + key);
        if (!simple && !reached && !overload) status = detailedOutcome();
        if (!simple && feed && reached && !overload && !partial) status = tr("accel.astra.feed_short");
        text(g, x, top, w, status, color);
        var unit = collision ? "J" : tr("accel.unit.ms").getString();
        String progress = String.format(Locale.ROOT, "%,d / %,d %s", value, target, unit);
        Component reading = simple ? tr(collision ? "accel.astra.energy" : "accel.astra.speed", progress)
                : Component.literal(progress);
        text(g, x, top + (simple ? 13 : 11), w, reading, OritechTheme.TEXT_LIGHT);
        int bar = top + (simple ? 25 : 21);
        g.fill(x, bar, x + w, bar + 4, 0xFF101319);
        int fill = (int) Math.clamp(value * w / Math.max(1, target), 0, w);
        if (fill > 0) g.fill(x, bar, x + fill, bar + 4, color);
    }

    private boolean targetReached() {
        var sim = WB.simulation;
        if (sim == null || !sim.isSuccess(WB.effectiveTargetSpeed())) return false;
        return WB.goalMode.isCollisionGoal() == (sim.status() == AcceleratorSimulation.Status.COLLIDED);
    }

    private void drawParts(GuiGraphicsExtractor g) {
        text(g, 289, 35, 213, tr("accel.astra.materials", WB.layout.totalBlocks()), OritechTheme.TEXT_DARK);
        OritechTheme.inset(g, 288, PARTS_Y, 216, PARTS_H);
        drawMaterialList(g, 288, PARTS_Y, 216, PARTS_H, SIMPLE_LIST_ROWS, 18);
    }

    private void dragParts(double y) {
        int count = WB.layout.blockCounts().size();
        int rows = isSimple() ? SIMPLE_LIST_ROWS : LIST_ROWS;
        if (count <= rows) return;
        int track = (isSimple() ? PARTS_H : REPORT_H) - 6;
        int thumb = Math.max(12, track * rows / count);
        double fraction = (y - (isSimple() ? PARTS_Y : REPORT_Y) - 3 - thumb * 0.5) / (track - thumb);
        WB.blockScrollOffset = (int) Math.round(Math.clamp(fraction, 0.0, 1.0) * (count - rows));
    }

    private void drawCanvas(GuiGraphicsExtractor g) {
        OritechTheme.inset(g, CANVAS_X, CANVAS_Y, CANVAS_W, CANVAS_H);
        float cellPx = cellPixelSize();
        float totalW = WB.layout.width() * cellPx;
        float totalH = WB.layout.length() * cellPx;
        float ox = CANVAS_X + (CANVAS_W - totalW) / 2f - WB.panX * cellPx;
        float oz = CANVAS_Y + (CANVAS_H - totalH) / 2f - WB.panZ * cellPx;

        int w = WB.layout.width(), l = WB.layout.length();
        // Pass 1: checkerboard floor grid
        for (int z = 0; z < l; z++) {
            float py0 = oz + z * cellPx;
            float py1 = py0 + cellPx;
            if (py1 < CANVAS_Y + 1 || py0 > CANVAS_Y + CANVAS_H - 1) continue;
            for (int x = 0; x < w; x++) {
                float px0 = ox + x * cellPx;
                float px1 = px0 + cellPx;
                if (px1 < CANVAS_X + 1 || px0 > CANVAS_X + CANVAS_W - 1) continue;

                int x0 = Math.max(CANVAS_X + 1, Math.round(px0));
                int y0 = Math.max(CANVAS_Y + 1, Math.round(py0));
                int x1 = Math.min(CANVAS_X + CANVAS_W - 1, Math.round(px1));
                int y1 = Math.min(CANVAS_Y + CANVAS_H - 1, Math.round(py1));
                if (x1 <= x0 || y1 <= y0) continue;

                int bg = ((x + z) & 1) == 0 ? 0xFF282E36 : 0xFF232930;
                g.fill(x0, y0, x1, y1, bg);
            }
        }

        // Pass 2: connected beam path lines underneath block cells so gaps show vivid cyan guides
        // while golden-yellow motors and cyan rings stay pure and high-contrast!
        for (float[] seg : cachedBeamSegments) {
            drawCanvasLine(g,
                    ox + seg[0] * cellPx, oz + seg[1] * cellPx,
                    ox + seg[2] * cellPx, oz + seg[3] * cellPx,
                    0x994CEEFF);
        }

        // Pass 3: solid high-contrast part blocks + zoomed cell glyphs
        for (int z = 0; z < l; z++) {
            float py0 = oz + z * cellPx;
            float py1 = py0 + cellPx;
            if (py1 < CANVAS_Y + 1 || py0 > CANVAS_Y + CANVAS_H - 1) continue;
            for (int x = 0; x < w; x++) {
                AcceleratorParts.Kind k = WB.layout.get(x, z);
                if (k == AcceleratorParts.Kind.EMPTY) continue;
                float px0 = ox + x * cellPx;
                float px1 = px0 + cellPx;
                if (px1 < CANVAS_X + 1 || px0 > CANVAS_X + CANVAS_W - 1) continue;

                int x0 = Math.max(CANVAS_X + 1, Math.round(px0));
                int y0 = Math.max(CANVAS_Y + 1, Math.round(py0));
                int x1 = Math.min(CANVAS_X + CANVAS_W - 1, Math.round(px1));
                int y1 = Math.min(CANVAS_Y + CANVAS_H - 1, Math.round(py1));
                if (x1 <= x0 || y1 <= y0) continue;

                int pad = cellPx >= 6f ? 1 : 0;
                int fx0 = Math.min(x1 - 1, x0 + pad);
                int fy0 = Math.min(y1 - 1, y0 + pad);
                int fx1 = Math.max(fx0 + 1, x1 - pad);
                int fy1 = Math.max(fy0 + 1, y1 - pad);
                g.fill(fx0, fy0, fx1, fy1, k.color());

                if (cellPx >= 6.5f) {
                    drawCellGlyph(g, x, z, k, fx0, fy0, fx1, fy1);
                }
            }
        }

        // Pass 3b: subtle 2D indicator for Plug-and-Play auxiliary vanilla redstone placements on empty track cells
        var extras = WB.layout.extraPlacements();
        if (!extras.isEmpty()) {
            for (var ex : extras) {
                if (WB.layout.get(ex.x(), ex.z()) != AcceleratorParts.Kind.EMPTY) continue;
                float px0 = ox + ex.x() * cellPx;
                float py0 = oz + ex.z() * cellPx;
                float px1 = px0 + cellPx;
                float py1 = py0 + cellPx;
                if (px1 < CANVAS_X + 1 || px0 > CANVAS_X + CANVAS_W - 1
                        || py1 < CANVAS_Y + 1 || py0 > CANVAS_Y + CANVAS_H - 1) continue;
                int x0 = Math.max(CANVAS_X + 1, Math.round(px0));
                int y0 = Math.max(CANVAS_Y + 1, Math.round(py0));
                int x1 = Math.min(CANVAS_X + CANVAS_W - 1, Math.round(px1));
                int y1 = Math.min(CANVAS_Y + CANVAS_H - 1, Math.round(py1));
                if (x1 <= x0 || y1 <= y0) continue;
                int col = switch (ex.blockId()) {
                    case "minecraft:redstone_wire" -> 0xFFE03838;
                    case "minecraft:comparator" -> 0xFFFF7A45;
                    case "minecraft:repeater" -> 0xFFFF5252;
                    case "minecraft:dropper" -> 0xFF8C96A4;
                    case "minecraft:stone_button" -> 0xFFC8D0DC;
                    default -> 0xFF4A505A;
                };
                if ("minecraft:smooth_stone".equals(ex.blockId())) {
                    g.fill(x0, y0, x1, y1, col);
                } else {
                    int inset = cellPx >= 5f ? 1 : 0;
                    int fx0 = Math.min(x1 - 1, x0 + inset);
                    int fy0 = Math.min(y1 - 1, y0 + inset);
                    int fx1 = Math.max(fx0 + 1, x1 - inset);
                    int fy1 = Math.max(fy0 + 1, y1 - inset);
                    g.fill(fx0, fy0, fx1, fy1, col);
                }
            }
        }

        // Subtle dashed redstone link inside the hollow ring showing Sensor -> Trigger target (C2 or SW)
        var guide = cachedGuide;
        if (guide != null && guide.usesSpeedTrigger() && guide.hasSensor()) {
            BlockPos rsTarget = guide.effectiveMode() == AcceleratorSimulation.InjectionMode.SINGLE_BEAM_SWITCH
                    ? guide.switchRingCell()
                    : (guide.hasController2() ? guide.controller2().cell() : null);
            if (rsTarget != null) {
                drawCanvasDashedLine(g,
                        ox + (guide.sensorCell().getX() + 0.5f) * cellPx,
                        oz + (guide.sensorCell().getZ() + 0.5f) * cellPx,
                        ox + (rsTarget.getX() + 0.5f) * cellPx,
                        oz + (rsTarget.getZ() + 0.5f) * cellPx,
                        0xBBFF4C4C);
            }
        }

        // Failure / collision highlights + live 2D particle dots
        var sim = WB.simulation;
        if (sim != null) {
            if (sim.failureCell() != null) {
                drawMarker(g, ox, oz, cellPx, sim.failureCell(), 0xFFFF3B42);
            }
            if (sim.collisionCell() != null && (!isSimple() || WB.goalMode.isCollisionGoal())) {
                drawMarker(g, ox, oz, cellPx, sim.collisionCell(), 0xFFFFD84D);
            }
            if (!sim.frames().isEmpty()) {
                int idx = Math.clamp(WB.playbackFrameIndex, 0, sim.frames().size() - 1);
                var frame = sim.frames().get(idx);
                for (var dot : frame.particles()) {
                    int dx = Math.round(ox + (float) dot.x() * cellPx);
                    int dz = Math.round(oz + (float) dot.z() * cellPx);
                    if (dx >= CANVAS_X + 2 && dx < CANVAS_X + CANVAS_W - 2
                            && dz >= CANVAS_Y + 2 && dz < CANVAS_Y + CANVAS_H - 2) {
                        int col = dot.controllerIndex() == 0 ? 0xFF7CF7FF : 0xFFFFB24A;
                        g.fill(dx - 2, dz - 2, dx + 2, dz + 2, col);
                    }
                }
            }
        }

        // Show subtle 3D viewport focus window on 2D minimap whenever 3D view is zoomed in!
        if (WB.previewZoom > 1.25f && !cachedPlacements.isEmpty()) {
            drawPreviewFocusRect(g, ox, oz, cellPx);
        }

        // Crisp high-contrast pins + outlined inward 3x5 micro-tags (C1, C2, S, SW) with clean ring clearance
        if (guide != null) {
            float midPxX = ox + w * 0.5f * cellPx;
            float midPxY = oz + l * 0.5f * cellPx;
            if (guide.hasSensor()) {
                drawKeyPin(g, ox, oz, cellPx, guide.sensorCell(), 0xFF9E8CFF, 0xFF231B45);
                drawMicroTag(g, ox, oz, cellPx, guide.sensorCell(), midPxX, midPxY, false, Point.S, 0xFFE2DCFF, 0xCC7E6CE6);
            }
            if (guide.hasSwitchRing()) {
                drawKeyPin(g, ox, oz, cellPx, guide.switchRingCell(), 0xFFFF5C8A, 0xFF3B0C1C);
                drawMicroTag(g, ox, oz, cellPx, guide.switchRingCell(), midPxX, midPxY, false, Point.SW, 0xFFFFB8CE, 0xCCE83A6F);
            }
            if (guide.hasController1()) {
                drawControllerPin(g, ox, oz, cellPx, guide.controller1(), 0xFFFF6E4A);
                drawMicroTag(g, ox, oz, cellPx, guide.controller1().cell(), midPxX, midPxY, true, Point.C1, 0xFFFFAA91, 0xCCD95838);
            }
            if (guide.hasController2()) {
                drawControllerPin(g, ox, oz, cellPx, guide.controller2(), 0xFFFFB24A);
                drawMicroTag(g, ox, oz, cellPx, guide.controller2().cell(), midPxX, midPxY, true, Point.C2, 0xFFFFDA99, 0xCCD99336);
            }
        }

        // Active part readout & bottom hint
        Component partShort = tr("accel.part_short." + WB.selectedPart.name().toLowerCase(Locale.ROOT));
        text(g, CANVAS_X, 163, CANVAS_W, tr("accel.selected_part", partShort), OritechTheme.TEXT_DARK);
        text(g, CANVAS_X, 214, CANVAS_W, tr("accel.canvas_hint"), OritechTheme.TEXT_DARK_MUTED);
    }

    private void drawCanvasLine(GuiGraphicsExtractor g, float x0, float y0, float x1, float y1, int color) {
        float dx = x1 - x0, dy = y1 - y0;
        int steps = Math.max(1, Math.min(200, (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy)))));
        for (int i = 0; i <= steps; i++) {
            int px = Math.round(x0 + dx * i / steps);
            int py = Math.round(y0 + dy * i / steps);
            if (px > CANVAS_X && px < CANVAS_X + CANVAS_W - 1 && py > CANVAS_Y && py < CANVAS_Y + CANVAS_H - 1) {
                g.fill(px, py, px + 1, py + 1, color);
            }
        }
    }

    private void drawCanvasDashedLine(GuiGraphicsExtractor g, float x0, float y0, float x1, float y1, int color) {
        float dx = x1 - x0, dy = y1 - y0;
        int steps = Math.max(1, Math.min(200, (int) Math.ceil(Math.hypot(dx, dy))));
        for (int i = 3; i < steps - 3; i++) {
            if ((i % 6) >= 3) continue;
            int px = Math.round(x0 + dx * i / steps);
            int py = Math.round(y0 + dy * i / steps);
            if (px > CANVAS_X + 1 && px < CANVAS_X + CANVAS_W - 2 && py > CANVAS_Y + 1 && py < CANVAS_Y + CANVAS_H - 2) {
                g.fill(px, py, px + 1, py + 1, color);
            }
        }
    }

    private void drawMicroTag(GuiGraphicsExtractor g, float ox, float oz, float cellPx, BlockPos cell,
                              float midPxX, float midPxY, boolean outsideTrack, Point point, int fg, int border) {
        if (!tour.showLabels) return;
        String label = point.name();
        float cx = ox + (cell.getX() + 0.5f) * cellPx;
        float cy = oz + (cell.getZ() + 0.5f) * cellPx;
        if (cx < CANVAS_X + 2 || cx > CANVAS_X + CANVAS_W - 2 || cy < CANVAS_Y + 2 || cy > CANVAS_Y + CANVAS_H - 2) {
            return;
        }
        int textW = label.length() * 4 - 1;
        int pillW = textW + 4;
        int pillH = 9;
        float vx = midPxX - cx;
        float vy = midPxY - cy;
        float vLen = (float) Math.hypot(vx, vy);
        float shift = outsideTrack
                ? Math.max(12f, cellPx * 1.7f + 5.5f)
                : Math.max(9.5f, cellPx * 0.85f + 5.5f);
        float effShift = vLen > 1f ? Math.min(shift, Math.max(9.5f, vLen * 0.85f)) : shift;
        float tx = cx + (vLen > 1f ? (vx / vLen) * effShift : 0f) - pillW * 0.5f;
        float ty = cy + (vLen > 1f ? (vy / vLen) * effShift : -effShift) - pillH * 0.5f;
        int x0 = Math.clamp(Math.round(tx), CANVAS_X + 2, CANVAS_X + CANVAS_W - 2 - pillW);
        int y0 = Math.clamp(Math.round(ty), CANVAS_Y + 2, CANVAS_Y + CANVAS_H - 2 - pillH);
        // Keep neighboring tags individually clickable even on tightly packed tracks.
        int top = CANVAS_Y + 2, bottom = CANVAS_Y + CANVAS_H - 2 - pillH;
        int above = y0, below = y0;
        for (int pass = 0; pass < mapTags.size(); pass++) {
            for (var tag : mapTags) {
                if (x0 >= tag.x() + tag.width() + 1 || x0 + pillW + 1 <= tag.x()) continue;
                if (Math.abs(above - tag.y()) <= pillH) above = tag.y() - pillH - 1;
                if (Math.abs(below - tag.y()) <= pillH) below = tag.y() + pillH + 1;
            }
        }
        y0 = above >= top && (below > bottom || y0 - above < below - y0) ? above : below;
        mapTags.add(new MapTag(point, x0, y0, pillW, pillH));
        if (point == (hoveredPoint != null ? hoveredPoint : tour.focused())) {
            border = 0xFFFFFFFF;
            fg = 0xFFFFFFFF;
        }
        g.fill(x0, y0, x0 + pillW, y0 + pillH, 0xE810141B);
        g.outline(x0, y0, pillW, pillH, border);
        int gx = x0 + 2;
        for (int i = 0; i < label.length(); i++) {
            drawMicroChar(g, gx, y0 + 2, label.charAt(i), fg);
            gx += 4;
        }
    }

    private static void drawMicroChar(GuiGraphicsExtractor g, int x, int y, char ch, int color) {
        int bits = switch (ch) {
            case 'C' -> 0b111_100_100_100_111;
            case '1' -> 0b010_110_010_010_111;
            case '2' -> 0b111_001_111_100_111;
            case 'S' -> 0b111_100_111_001_111;
            case 'W' -> 0b101_101_101_111_101;
            case 'X' -> 0b101_101_010_101_101;
            default -> 0;
        };
        for (int row = 0; row < 5; row++) {
            for (int col = 0; col < 3; col++) {
                int shift = (4 - row) * 3 + (2 - col);
                if (((bits >> shift) & 1) != 0) {
                    g.fill(x + col, y + row, x + col + 1, y + row + 1, color);
                }
            }
        }
    }

    private void drawKeyPin(GuiGraphicsExtractor g, float ox, float oz, float cellPx,
                            BlockPos cell, int brightColor, int darkCore) {
        int cx = Math.round(ox + (cell.getX() + 0.5f) * cellPx);
        int cy = Math.round(oz + (cell.getZ() + 0.5f) * cellPx);
        int r = Math.max(2, Math.min(4, Math.round(cellPx * 0.45f)));
        if (cx - r < CANVAS_X + 1 || cx + r >= CANVAS_X + CANVAS_W - 1
                || cy - r < CANVAS_Y + 1 || cy + r >= CANVAS_Y + CANVAS_H - 1) return;
        g.fill(cx - r, cy - r, cx + r + 1, cy + r + 1, brightColor);
        if (r >= 2) g.fill(cx - r + 1, cy - r + 1, cx + r, cy + r, darkCore);
        g.fill(cx, cy, cx + 1, cy + 1, brightColor);
    }

    private void drawControllerPin(GuiGraphicsExtractor g, float ox, float oz, float cellPx,
                                   AcceleratorRedstoneGuide.ControllerPoint ctrl, int color) {
        drawKeyPin(g, ox, oz, cellPx, ctrl.cell(), color, 0xFF3A120A);
        // Tiny yellow launch direction indicator tip showing CCW/CW launch vector!
        int[] launch = AcceleratorOrientationSolver.controllerLaunchVector(ctrl.facing());
        int[] entry = AcceleratorOrientationSolver.controllerEntryOffset(ctrl.facing());
        int lx = Math.round(ox + (ctrl.cell().getX() + entry[0] + 0.5f + launch[0] * 0.9f) * cellPx);
        int ly = Math.round(oz + (ctrl.cell().getZ() + entry[1] + 0.5f + launch[1] * 0.9f) * cellPx);
        if (lx > CANVAS_X + 1 && lx < CANVAS_X + CANVAS_W - 2 && ly > CANVAS_Y + 1 && ly < CANVAS_Y + CANVAS_H - 2) {
            g.fill(lx - 1, ly - 1, lx + 1, ly + 1, 0xFFFFF07A);
        }
    }

    private void drawPreviewFocusRect(GuiGraphicsExtractor g, float ox, float oz, float cellPx) {
        int[] b = AssemblyPreview.computeOccupiedBounds(cachedPlacements, WB.layout.width(), WB.layout.length());
        float spanW = Math.max(2f, (b[1] - b[0]) / WB.previewZoom);
        float spanL = Math.max(2f, (b[3] - b[2]) / WB.previewZoom);
        float fcx = (b[0] + b[1]) * 0.5f + WB.previewPanX;
        float fcz = (b[2] + b[3]) * 0.5f + WB.previewPanZ;
        int x0 = Math.clamp(Math.round(ox + (fcx - spanW * 0.5f) * cellPx), CANVAS_X + 1, CANVAS_X + CANVAS_W - 2);
        int y0 = Math.clamp(Math.round(oz + (fcz - spanL * 0.5f) * cellPx), CANVAS_Y + 1, CANVAS_Y + CANVAS_H - 2);
        int x1 = Math.clamp(Math.round(ox + (fcx + spanW * 0.5f) * cellPx), CANVAS_X + 2, CANVAS_X + CANVAS_W - 1);
        int y1 = Math.clamp(Math.round(oz + (fcz + spanL * 0.5f) * cellPx), CANVAS_Y + 2, CANVAS_Y + CANVAS_H - 1);
        if (x1 - x0 >= 4 && y1 - y0 >= 4) {
            g.outline(x0, y0, x1 - x0, y1 - y0, 0xCCFFFFFF);
        }
    }

    private void drawCellGlyph(GuiGraphicsExtractor g, int gx, int gz, AcceleratorParts.Kind k,
                               int x0, int y0, int x1, int y1) {
        int cx = (x0 + x1) / 2;
        int cy = (y0 + y1) / 2;
        var props = cachedSolved.getOrDefault(AcceleratorLayout.pack(gx, gz), Map.of());
        if (k == AcceleratorParts.Kind.CONTROLLER) {
            Direction f = AcceleratorOrientationSolver.parseDirection(props.get("facing"), Direction.NORTH);
            int[] launch = AcceleratorOrientationSolver.controllerLaunchVector(f);
            g.fill(cx - 1, cy - 1, cx + 1, cy + 1, 0xFFFFFFFF);
            g.fill(cx + launch[0] * 2 - 1, cy + launch[1] * 2 - 1,
                    cx + launch[0] * 2 + 1, cy + launch[1] * 2 + 1, 0xFFFFF08A);
        } else if (k == AcceleratorParts.Kind.RING || k == AcceleratorParts.Kind.SWITCH_RING) {
            String bent = props.getOrDefault("bent", "0");
            if (!"0".equals(bent)) {
                g.fill(cx - 1, cy - 1, cx + 2, cy + 2, 0xFF102028);
            }
        } else if (k == AcceleratorParts.Kind.MOTOR) {
            g.fill(cx, y0 + 1, cx + 1, y1 - 1, 0xFF3D2E08);
            g.fill(x0 + 1, cy, x1 - 1, cy + 1, 0xFF3D2E08);
        }
    }

    private void drawMarker(GuiGraphicsExtractor g, float ox, float oz, float cellPx, BlockPos cell, int color) {
        int mx = Math.round(ox + cell.getX() * cellPx);
        int mz = Math.round(oz + cell.getZ() * cellPx);
        int size = Math.max(4, Math.round(cellPx));
        if (mx + size < CANVAS_X + 1 || mx > CANVAS_X + CANVAS_W - 1
                || mz + size < CANVAS_Y + 1 || mz > CANVAS_Y + CANVAS_H - 1) return;
        g.outline(Math.max(CANVAS_X + 1, mx - 1), Math.max(CANVAS_Y + 1, mz - 1),
                Math.min(size + 2, CANVAS_W - 2), Math.min(size + 2, CANVAS_H - 2), color);
    }

    private void drawCenterScene(GuiGraphicsExtractor g) {
        text(g, PREVIEW_X, TOOL_Y + 4, 16, Component.literal("3D"), OritechTheme.TEXT_DARK);
        drawPreviewBox(g, PREVIEW_X, PREVIEW_Y, PREVIEW_W, PREVIEW_H, WB.showBeam3d);
    }

    private void drawPreviewBox(GuiGraphicsExtractor g, int px, int py, int pw, int ph, boolean showBeam) {
        OritechTheme.inset(g, px, py, pw, ph);
        if (!cachedPlacements.isEmpty()) {
            var markers = buildPreviewMarkers();
            AssemblyPreview.BeamOverlay overlay;
            if (showBeam) {
                var particles = new ArrayList<float[]>(2);
                var sim = WB.simulation;
                if (sim != null && !sim.frames().isEmpty()) {
                    int idx = Math.clamp(WB.playbackFrameIndex, 0, sim.frames().size() - 1);
                    for (var dot : sim.frames().get(idx).particles()) {
                        int rgb = dot.controllerIndex() == 0 ? 0x7CF7FF : 0xFFB24A;
                        particles.add(new float[]{ (float) dot.x(), (float) dot.z(), Float.intBitsToFloat(rgb) });
                    }
                }
                overlay = new AssemblyPreview.BeamOverlay(cachedBeamSegments, particles, markers);
            } else {
                overlay = new AssemblyPreview.BeamOverlay(List.of(), List.of(), markers);
            }
            var frame = AssemblyPreview.drawAccelerator(g, cachedPlacements,
                    WB.layout.width(), WB.layout.length(),
                    WB.previewOrientation, WB.previewZoom,
                    WB.previewPanX, WB.previewPanZ,
                    px + 1, py + 1, pw - 2, ph - 2,
                    overlay);
            g.nextStratum();
            tour.drawLabels(g, frame, hoveredPoint, px, py, pw, ph);
        } else {
            paragraph(g, px + 8, py + Math.max(20, ph / 3), pw - 16, 4,
                    tr(isSimple() ? "accel.astra.no_layout" : "accel.empty_canvas"), OritechTheme.TEXT_MUTED);
        }
    }

    private List<float[]> buildPreviewMarkers() {
        var markers = new ArrayList<float[]>(6);
        var guide = cachedGuide;
        if (guide != null) {
            if (guide.hasController1()) {
                BlockPos c = guide.controller1().cell();
                markers.add(new float[]{ c.getX(), c.getZ(), Float.intBitsToFloat(0xFFFF6E4A) });
            }
            if (guide.hasController2()) {
                BlockPos c = guide.controller2().cell();
                markers.add(new float[]{ c.getX(), c.getZ(), Float.intBitsToFloat(0xFFFFB24A) });
            }
            if (guide.hasSensor()) {
                BlockPos s = guide.sensorCell();
                markers.add(new float[]{ s.getX(), s.getZ(), Float.intBitsToFloat(0xFF9E8CFF) });
            }
            if (guide.hasSwitchRing()) {
                BlockPos sw = guide.switchRingCell();
                markers.add(new float[]{ sw.getX(), sw.getZ(), Float.intBitsToFloat(0xFFE83A6F) });
            }
        }
        var sim = WB.simulation;
        if (sim != null) {
            if (sim.failureCell() != null) {
                BlockPos f = sim.failureCell();
                markers.add(new float[]{ f.getX(), f.getZ(), Float.intBitsToFloat(0xFFFF3B42) });
            }
            if (sim.collisionCell() != null && (!isSimple() || WB.goalMode.isCollisionGoal())) {
                BlockPos col = sim.collisionCell();
                markers.add(new float[]{ col.getX(), col.getZ(), Float.intBitsToFloat(0xFFFFE45C) });
            }
        }
        return markers;
    }

    private void drawRightPanel(GuiGraphicsExtractor g, ClientRuntimeConfig.Compatibility compat) {
        OritechTheme.inset(g, REPORT_X, REPORT_Y, REPORT_W, REPORT_H);

        if (showMaterials) {
            drawMaterialList(g, REPORT_X, REPORT_Y, REPORT_W, REPORT_H, LIST_ROWS, 17);
            return;
        }
        drawTelemetryReport(g, compat);
    }

    private void drawMaterialList(GuiGraphicsExtractor g, int rx, int ry0, int rw, int rh, int rows, int rowH) {
        var counts = WB.layout.blockCounts().entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).toList();
        int maxOff = Math.max(0, counts.size() - rows);
        WB.blockScrollOffset = Math.clamp(WB.blockScrollOffset, 0, maxOff);
        if (counts.isEmpty()) {
            text(g, rx + 6, ry0 + 8, rw - 12, tr("empty"), OritechTheme.TEXT_MUTED);
            return;
        }
        int rowRight = maxOff > 0 ? rx + rw - 7 : rx + rw - 2;
        for (int r = 0; r < rows && WB.blockScrollOffset + r < counts.size(); r++) {
            var e = counts.get(WB.blockScrollOffset + r);
            int ry = ry0 + 3 + r * rowH;
            var blk = BuiltInRegistries.BLOCK.getValue(Identifier.parse(e.getKey()));
            g.fakeItem(new ItemStack(blk), rx + 3, ry);
            String num = Integer.toString(e.getValue());
            int nw = Minecraft.getInstance().font.width(num);
            int textW = Math.max(20, (rowRight - nw - 6) - (rx + 21));
            text(g, rx + 21, ry + 4, textW, blk.getName(), OritechTheme.TEXT_LIGHT);
            text(g, rowRight - 3 - nw, ry + 4, nw + 2, Component.literal(num), OritechTheme.ORANGE_BRIGHT);
        }
        if (maxOff > 0) {
            int sx = rx + rw - 5;
            int sh = rh - 6;
            int thumb = Math.max(12, sh * rows / counts.size());
            int sy = ry0 + 3 + (sh - thumb) * WB.blockScrollOffset / maxOff;
            g.fill(sx, ry0 + 3, sx + 3, ry0 + 3 + sh, 0xFF14161A);
            g.fill(sx, sy, sx + 3, sy + thumb, OritechTheme.ORANGE_BRIGHT);
        }
    }

    private void drawTelemetryReport(GuiGraphicsExtractor g, ClientRuntimeConfig.Compatibility compat) {
        int tx = REPORT_X + 4;
        int tw = REPORT_W - 8;
        if (compat == ClientRuntimeConfig.Compatibility.WAITING) {
            paragraph(g, tx, REPORT_Y + 6, tw, 5, tr("waiting"), OritechTheme.TEXT_MUTED);
            return;
        }
        if (compat == ClientRuntimeConfig.Compatibility.INCOMPATIBLE) {
            paragraph(g, tx, REPORT_Y + 6, tw, 5,
                    issueText(ClientRuntimeConfig.acceleratorRuntimeIssue()), OritechTheme.STATUS_ALERT);
            paragraph(g, tx, REPORT_Y + 64, tw, 4,
                    tr("install", ClientRuntimeConfig.latestCompatible()), OritechTheme.STATUS_ALERT);
            return;
        }

        var sim = WB.simulation;
        if (sim == null) {
            paragraph(g, tx, REPORT_Y + 8, tw, 5, tr("accel.empty_canvas"), OritechTheme.TEXT_MUTED);
            return;
        }

        int target = WB.effectiveTargetSpeed();
        drawGoalMeter(g, tx, REPORT_Y + 4, tw, false);
        int y = REPORT_Y + DETAIL_TOP;
        text(g, tx, y, tw, tr("accel.stat.peak_laps", sim.peakSpeed(), sim.lapsCompleted()), OritechTheme.TEXT_LIGHT);
        y += DETAIL_STEP;
        boolean timeWarn = WB.lastDesignResult != null && WB.lastDesignResult.timeLimitMissed();
        text(g, tx, y, tw, tr("accel.stat.time",
                String.format(Locale.ROOT, "%.1f", sim.secondsElapsed()), sim.ticksElapsed()),
                timeWarn ? OritechTheme.STATUS_WARN : OritechTheme.TEXT_LIGHT);
        y += DETAIL_STEP;
        text(g, tx, y, tw, tr("accel.stat.rf", formatRf(sim.totalMotorRf())), OritechTheme.TEXT_LIGHT);
        y += DETAIL_STEP;
        text(g, tx, y, tw, tr("accel.stat.rf_tick", formatRf((long) Math.round(sim.averageRfPerTick()))),
                OritechTheme.TEXT_MUTED);
        y += DETAIL_STEP;
        long cap = ClientRuntimeConfig.acceleratorConfig().motorRfCapacity();
        boolean tickOverload = sim.singleTickMotorOverload(cap);
        int motorCol = tickOverload ? OritechTheme.STATUS_ALERT
                : (sim.motorBufferExceeded() ? OritechTheme.STATUS_WARN : OritechTheme.TEXT_MUTED);
        text(g, tx, y, tw, tr("accel.stat.motor_tick", formatRfShort(sim.peakMotorRfPerTick()), formatRfShort(cap)), motorCol);
        y += DETAIL_STEP;
        int triggerLvl = AcceleratorConfig.guaranteedTriggerComparator(target);
        int triggerMin = AcceleratorConfig.minSpeedForComparator(triggerLvl) - 1;
        text(g, tx, y, tw, tr("accel.stat.trigger", triggerLvl, triggerMin), OritechTheme.TEXT_MUTED);
        y += DETAIL_STEP;
        if (WB.designStatus != null) {
            int stCol = WB.designStatusWarning ? OritechTheme.STATUS_WARN : OritechTheme.TEXT_LIGHT;
            text(g, tx, y, tw, WB.designStatus, stCol);
        } else {
            text(g, tx, y, tw, tr("accel.stat.tachyon", formatRf(sim.estimatedTachyonRf())),
                    sim.estimatedTachyonRf() > 0 ? OritechTheme.TEXT_LIGHT : OritechTheme.TEXT_MUTED);
        }
        // Subtle 10th line if space permits and designStatus replaced tachyon line
        if (WB.designStatus != null && sim.estimatedTachyonRf() > 0) {
            text(g, tx, y + DETAIL_STEP, tw, tr("accel.stat.tachyon", formatRf(sim.estimatedTachyonRf())), OritechTheme.TEXT_LIGHT);
        }
    }

    private void drawTargetPickerOverlay(GuiGraphicsExtractor g, int tx, int ty, int tw, int th) {
        int iconY = ty + Math.max(1, (th - 16) / 2);
        int textY = ty + (th - 8) / 2;
        boolean simple = isSimple();
        if (WB.goalMode == AcceleratorDesigner.GoalMode.COLLISION_RECIPE && WB.selectedRecipe() != null) {
            var recipe = WB.selectedRecipe();
            String countSuffix = recipe.outputCount() > 1 ? " ×" + recipe.outputCount() : "";
            Identifier id = Identifier.tryParse(recipe.outputId());
            if (id != null && BuiltInRegistries.ITEM.containsKey(id)) {
                var stack = new ItemStack(BuiltInRegistries.ITEM.getValue(id));
                g.fakeItem(stack, tx + 3, iconY);
                String label = stack.getHoverName().getString() + countSuffix;
                text(g, tx + 21, textY, tw - 33,
                        simple ? tr("accel.astra.choose", label) : Component.literal(label),
                        OritechTheme.TEXT_LIGHT);
            } else {
                text(g, tx + 5, textY, tw - 17,
                        Component.literal(recipe.outputId() + countSuffix),
                        OritechTheme.TEXT_LIGHT);
            }
        } else {
            String iconId = switch (WB.goalMode) {
                case NETHER_PORTAL -> "minecraft:obsidian";
                case END_PORTAL -> "minecraft:end_portal_frame";
                case BLACK_HOLE -> BuiltInRegistries.ITEM.containsKey(Identifier.parse("oritech:black_hole_block"))
                        ? "oritech:black_hole_block" : "minecraft:ender_eye";
                default -> "oritech:accelerator_sensor";
            };
            ItemStack icon = AcceleratorTargetPickerScreen.resolveIcon(iconId);
            if (!icon.isEmpty()) g.fakeItem(icon, tx + 3, iconY);
            Component label = tr("accel.goal." + WB.goalMode.name().toLowerCase(Locale.ROOT));
            text(g, tx + 21, textY, tw - 33,
                    simple ? tr("accel.astra.choose", label) : label,
                    OritechTheme.TEXT_LIGHT);
        }
        text(g, tx + tw - 10, textY, 8, Component.literal("▾"), OritechTheme.ORANGE_BRIGHT);
    }

    private void drawPaletteIcons(GuiGraphicsExtractor g) {
        for (int i = 0; i < AcceleratorParts.PALETTE.size(); i++) {
            var kind = AcceleratorParts.PALETTE.get(i);
            int bx = PALETTE_X + i * (PALETTE_BTN + 1);
            ItemStack icon = AcceleratorParts.iconFor(kind);
            if (!icon.isEmpty()) {
                g.fakeItem(icon, bx + 1, PALETTE_Y + 1);
            } else {
                g.fill(bx + 3, PALETTE_Y + 3, bx + PALETTE_BTN - 3, PALETTE_Y + PALETTE_BTN - 3, kind.color());
            }
            if (kind == AcceleratorParts.Kind.SWITCH_RING) {
                g.fill(bx + PALETTE_BTN - 5, PALETTE_Y + 2, bx + PALETTE_BTN - 2, PALETTE_Y + 5, 0xFFE83A6F);
            }
            // Color-coded legend dot in bottom-right corner linking palette icons directly to 2D map colors
            g.fill(bx + PALETTE_BTN - 5, PALETTE_Y + PALETTE_BTN - 5, bx + PALETTE_BTN - 1, PALETTE_Y + PALETTE_BTN - 1, 0xFF14181E);
            g.fill(bx + PALETTE_BTN - 4, PALETTE_Y + PALETTE_BTN - 4, bx + PALETTE_BTN - 2, PALETTE_Y + PALETTE_BTN - 2, kind.color());
            if (WB.selectedPart == kind) {
                g.outline(bx, PALETTE_Y, PALETTE_BTN, PALETTE_BTN, 0xFFFFDA66);
            }
        }
    }

    private record Control(int x, int y, int w, int h, Component label, Component tooltip,
                           boolean enabled, OritechTheme.ButtonStyle style, Runnable action) {
        boolean at(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }

        void draw(GuiGraphicsExtractor g, TextViewport viewport, double mx, double my) {
            OritechTheme.button(g, x, y, w, h, style, at(mx, my), enabled);
            if (!label.getString().isEmpty()) {
                int color = OritechTheme.buttonTextColor(style, enabled);
                viewport.line(g, Minecraft.getInstance().font, label, x + 2, y + (h - 8) / 2, w - 4, color, true);
            }
        }
    }

    private List<Control> activeButtons() {
        return isSimple() ? simpleButtons() : buttons();
    }

    private void addNavigation(List<Control> list, boolean simple) {
        list.add(new Control(348, 5, 74, 14, tr("switch_to_reactor"), tr("control.switch_to_reactor"),
                true, OritechTheme.ButtonStyle.DARK, JEIPlugin::openSimulator));
        list.add(new Control(426, 5, 84, 14, tr(simple ? "accel.astra.advanced" : "accel.mode.simple_btn"),
                tr(simple ? "accel.mode.advanced_tip" : "accel.mode.simple_tip"), true,
                OritechTheme.ButtonStyle.DARK, () -> {
                    if (tour.guiding()) tour.reset();
                    else tour.cancel();
                    optionsOpen = false;
                    showMaterials = false;
                    setUiMode(simple ? UiMode.ADVANCED : UiMode.SIMPLE);
                }));
    }

    private List<Control> simpleButtons() {
        var list = new ArrayList<Control>();
        boolean usable = ClientRuntimeConfig.isAcceleratorUsable() && !WB.designing();
        boolean rsOn = WB.isSimpleAutoRedstoneActive();
        boolean valid = usable && WB.simulation != null && WB.layout.validationErrors().isEmpty();
        boolean hasAnchor = ProjectionController.lockedAnchorFor(true).isPresent();

        addNavigation(list, true);
        list.add(new Control(221, 30, 53, 13, tr("accel.astra.labels"), tr("accel.astra.labels_tip"),
                true, tour.showLabels ? OritechTheme.ButtonStyle.LIGHT : OritechTheme.ButtonStyle.DARK,
                () -> tour.showLabels = !tour.showLabels));
        list.add(new Control(209, 205, 65, 17, tr("accel.astra.fit"), tr("accel.poi.fit_tip"),
                true, OritechTheme.ButtonStyle.DARK, () -> {
                    tour.manualCamera();
                    WB.resetPreviewView();
                }));

        if (showMaterials) {
            list.add(new Control(288, 206, 216, 16, tr("accel.astra.return"), tr("accel.astra.return"),
                    true, OritechTheme.ButtonStyle.DARK, () -> showMaterials = false));
            return list;
        }
        list.add(new Control(SIMPLE_TARGET_X, SIMPLE_TARGET_Y, SIMPLE_TARGET_W, SIMPLE_TARGET_H, Component.empty(),
                tr("accel.picker.open_tip"), usable, OritechTheme.ButtonStyle.DARK, () -> {
                    optionsOpen = false;
                    var mc = Minecraft.getInstance();
                    mc.setScreen(new AcceleratorTargetPickerScreen(mc.screen, WB::applySimpleTargetChoice, WB.currentTargetChoice()));
                }));
        var profile = tr("accel.astra." + WB.simplePriority.name().toLowerCase(Locale.ROOT));
        list.add(new Control(288, 81, 216, 16, tr("accel.astra.settings", profile,
                tr(rsOn ? "accel.astra.auto" : "accel.astra.manual")), tr("accel.astra.settings_tip"),
                usable, OritechTheme.ButtonStyle.DARK, () -> {
                    if (tour.guiding()) tour.reset();
                    optionsOpen = !optionsOpen;
                }));
        if (optionsOpen && usable) {
            int i = 0;
            for (var priority : AcceleratorDesigner.Priority.values()) {
                String name = priority.name().toLowerCase(Locale.ROOT);
                boolean selected = WB.simplePriority == priority;
                list.add(new Control(292 + i % 2 * 106, 105 + i / 2 * 19, 102, 17, tr("accel.astra." + name),
                        tr("accel.astra." + name + "_tip"), true,
                        selected ? OritechTheme.ButtonStyle.LIGHT : OritechTheme.ButtonStyle.DARK, () -> {
                            optionsOpen = false;
                            WB.simplePriority = priority;
                            WB.autoBuildCurrentTarget(rsOn);
                        }));
                i++;
            }
            list.add(new Control(292, 144, 208, 17, tr(rsOn ? "accel.astra.disable" : "accel.astra.enable"),
                    tr("accel.astra.toggle_tip"), true, OritechTheme.ButtonStyle.DARK, () -> {
                        optionsOpen = false;
                        WB.toggleSimpleAutoRedstone();
                    }));
            list.add(new Control(292, 164, 125, 17, tr("accel.astra.wiring"), tr("accel.rs.btn_tip"),
                    valid, OritechTheme.ButtonStyle.DARK, this::openWiring));
            list.add(new Control(420, 164, 80, 17, tr("accel.astra.close"), tr("accel.astra.close"),
                    true, OritechTheme.ButtonStyle.DARK, () -> optionsOpen = false));
        } else if (tour.guiding() && usable) {
            if (tour.current().point() == Point.S) {
                list.add(new Control(389, 104, 111, 14, tr("accel.astra.manual_step"), tr("accel.rs.btn_tip"),
                        true, OritechTheme.ButtonStyle.DARK, this::openWiring));
            }
            list.add(new Control(292, 166, 56, 15, tr("accel.astra.prev"), tr("accel.astra.prev"),
                    tour.index() > 0, OritechTheme.ButtonStyle.DARK, () -> tour.step(tour.index() - 1)));
            list.add(new Control(351, 166, 67, 15, tr("accel.astra.close"), tr("accel.astra.close"),
                    true, OritechTheme.ButtonStyle.DARK, tour::reset));
            Component next = tr(tour.last() ? "accel.astra.finish" : "accel.astra.next");
            list.add(new Control(421, 166, 79, 15, next, next, true, OritechTheme.ButtonStyle.ORANGE,
                    () -> tour.step(tour.index() + 1)));
        } else if (WB.simulation != null && usable) {
            boolean canGuide = valid && targetReached() && !cachedGuide.singleTickMotorOverload();
            list.add(new Control(292, 166, 208, 15, tr("accel.astra.launch"),
                    tr(canGuide ? "accel.astra.launch_tip" : "accel.astra.retry"), canGuide,
                    OritechTheme.ButtonStyle.ORANGE, () -> tour.step(0)));
        }
        list.add(new Control(288, 188, 106, 16, tr("accel.astra.parts"), tr("control.blocks"),
                usable, OritechTheme.ButtonStyle.DARK, () -> {
                    optionsOpen = false;
                    WB.blockScrollOffset = 0;
                    showMaterials = true;
                }));
        list.add(new Control(398, 188, 106, 16, tr("accel.astra.blueprint"),
                tr("accel.astra.blueprint_tip"), valid, OritechTheme.ButtonStyle.DARK, this::openBlueprintBench));
        list.add(new Control(288, 206, 216, 16,
                tr(hasAnchor ? "accel.simple.ghost_clear_btn" : "accel.simple.ghost_btn"),
                tr(hasAnchor ? "control.blueprint_clear" : "accel.project_tip"), valid || hasAnchor,
                OritechTheme.ButtonStyle.DARK,
                hasAnchor ? ProjectionController::clearLockedAnchor : ProjectionController::beginAccelerator));
        return list;
    }

    private void openWiring() {
        var mc = Minecraft.getInstance();
        mc.setScreen(new AcceleratorRedstoneScreen(mc.screen));
    }

    private List<Control> buttons() {
        var list = new ArrayList<Control>();

        addNavigation(list, false);

        // Column 1 (Left) toolbar: W-, W+, L-, L+, Sym
        list.add(new Control(10, TOOL_Y, 18, BUTTON_H, Component.literal("W-"), tr("control.width_minus"), true,
                OritechTheme.ButtonStyle.DARK, () -> resize(-2, 0)));
        list.add(new Control(30, TOOL_Y, 18, BUTTON_H, Component.literal("W+"), tr("control.width_plus"), true,
                OritechTheme.ButtonStyle.DARK, () -> resize(2, 0)));
        list.add(new Control(50, TOOL_Y, 18, BUTTON_H, Component.literal("L-"), tr("control.length_minus"), true,
                OritechTheme.ButtonStyle.DARK, () -> resize(0, -2)));
        list.add(new Control(70, TOOL_Y, 18, BUTTON_H, Component.literal("L+"), tr("control.length_plus"), true,
                OritechTheme.ButtonStyle.DARK, () -> resize(0, 2)));

        Component symLbl = switch (WB.symmetry) {
            case OFF -> tr("symmetry.off");
            case X -> tr("symmetry.x");
            case Z -> tr("symmetry.z");
            case QUAD -> tr("symmetry.quad");
        };
        list.add(new Control(90, TOOL_Y, 32, BUTTON_H, symLbl,
                tr("control.symmetry", WB.symmetry == AcceleratorWorkbench.Symmetry.OFF ? tr("none") : symLbl),
                true, WB.symmetry == AcceleratorWorkbench.Symmetry.OFF ? OritechTheme.ButtonStyle.DARK : OritechTheme.ButtonStyle.LIGHT,
                WB::cycleSymmetry));

        // Column 1 Palette buttons (6 items)
        for (int i = 0; i < AcceleratorParts.PALETTE.size(); i++) {
            var kind = AcceleratorParts.PALETTE.get(i);
            int bx = PALETTE_X + i * (PALETTE_BTN + 1);
            list.add(new Control(bx, PALETTE_Y, PALETTE_BTN, PALETTE_BTN, Component.empty(),
                    tr("accel.part." + kind.name().toLowerCase(Locale.ROOT)), true,
                    WB.selectedPart == kind ? OritechTheme.ButtonStyle.ORANGE : OritechTheme.ButtonStyle.DARK,
                    () -> WB.selectedPart = kind));
        }

        // Column 1 Utility row: Undo, Redo, 1:1, Clear
        list.add(new Control(10, 195, 24, BUTTON_H, Component.literal("↶"), tr("accel.undo"),
                WB.canUndo(), OritechTheme.ButtonStyle.DARK, WB::undo));
        list.add(new Control(36, 195, 24, BUTTON_H, Component.literal("↷"), tr("accel.redo"),
                WB.canRedo(), OritechTheme.ButtonStyle.DARK, WB::redo));
        list.add(new Control(62, 195, 28, BUTTON_H, Component.literal("1:1"), tr("accel.reset_view"), true,
                OritechTheme.ButtonStyle.DARK, () -> {
                    WB.gridZoom = 1.0f;
                    WB.panX = 0f;
                    WB.panZ = 0f;
                    tour.reset();
                }));
        list.add(new Control(92, 195, 30, BUTTON_H, Component.literal("✕"), tr("accel.clear"),
                true, OritechTheme.ButtonStyle.RED, WB::clearLayout));

        // Column 2 (Center) 3D scene header controls + Quick-Focus POI Bar + bottom Auto-Design button
        list.add(new Control(151, TOOL_Y, 42, BUTTON_H, tr("accel.astra.labels"), tr("accel.astra.map_labels_tip"),
                true, tour.showLabels ? OritechTheme.ButtonStyle.LIGHT : OritechTheme.ButtonStyle.DARK,
                () -> tour.showLabels = !tour.showLabels));
        list.add(new Control(195, TOOL_Y, 54, BUTTON_H,
                tr(WB.showBeam3d ? "accel.beam_on" : "accel.beam_off"), tr("accel.beam_tip"), true,
                WB.showBeam3d ? OritechTheme.ButtonStyle.LIGHT : OritechTheme.ButtonStyle.DARK,
                () -> WB.showBeam3d = !WB.showBeam3d));
        list.add(new Control(251, TOOL_Y, 33, BUTTON_H,
                Component.literal(String.format(Locale.ROOT, "%.1fx", WB.previewZoom)), tr("accel.reset_view"), true,
                OritechTheme.ButtonStyle.DARK, tour::reset));

        list.add(new Control(PREVIEW_X, POI_Y, 34, POI_H, tr("accel.poi.fit"), tr("accel.poi.fit_tip"),
                true, OritechTheme.ButtonStyle.DARK, tour::reset));
        int poiX = PREVIEW_X + 36;
        for (Point point : Point.values()) {
            boolean focused = point == tour.focused();
            list.add(new Control(poiX, POI_Y, 21, POI_H, Component.literal(point.name()), tr(point.tip),
                    tour.available(point), focused ? OritechTheme.ButtonStyle.LIGHT : OritechTheme.ButtonStyle.DARK,
                    () -> tour.moveTo(point)));
            poiX += 23;
        }

        boolean usable = ClientRuntimeConfig.isAcceleratorUsable();
        list.add(new Control(PREVIEW_X, 205, PREVIEW_W, 17, tr("auto"), tr("accel.auto.open_tip"),
                usable && !WB.designing(), OritechTheme.ButtonStyle.ORANGE, () -> {
                    var mc = Minecraft.getInstance();
                    mc.setScreen(new AcceleratorAutoDesignScreen(mc.screen));
                }));

        // Column 3 (Right) Clickable Scrollable Target Picker Button (NO < > arrows)
        list.add(new Control(TARGET_X, TARGET_Y, TARGET_W, TARGET_H, Component.empty(),
                tr("accel.picker.open_tip"), true, OritechTheme.ButtonStyle.DARK, () -> {
                    var mc = Minecraft.getInstance();
                    mc.setScreen(new AcceleratorTargetPickerScreen(mc.screen, WB::applyTargetChoice, WB.currentTargetChoice()));
                }));

        // Column 3 Controls Row 1: Injection mode + Blocks/Stats toggle
        list.add(new Control(TARGET_X, 64, 66, BUTTON_H,
                tr("accel.inject." + WB.injectionMode.name().toLowerCase(Locale.ROOT)),
                tr("accel.inject_tip"), true, OritechTheme.ButtonStyle.DARK, WB::cycleInjectionMode));
        list.add(new Control(TARGET_X + 68, 64, 52, BUTTON_H,
                tr(showMaterials ? "accel.stats_btn" : "blocks"), tr("control.blocks"), true,
                showMaterials ? OritechTheme.ButtonStyle.LIGHT : OritechTheme.ButtonStyle.DARK,
                () -> showMaterials = !showMaterials));

        // Column 3 Controls Row 2: Run/Pause + Speed + Redstone Setup Assistant!
        list.add(new Control(TARGET_X, 82, 40, BUTTON_H,
                tr(WB.playing ? "pause" : "run"), tr(WB.playing ? "control.pause" : "control.run"),
                usable, WB.playing ? OritechTheme.ButtonStyle.LIGHT : OritechTheme.ButtonStyle.DARK,
                () -> {
                    WB.playing = !WB.playing;
                    if (WB.playing && WB.simulation == null) WB.resimulate();
                }));
        list.add(new Control(TARGET_X + 42, 82, 22, BUTTON_H,
                Component.literal(WB.playbackSpeed + "x"), tr("accel.speed_tip"), true,
                OritechTheme.ButtonStyle.DARK,
                () -> WB.playbackSpeed = WB.playbackSpeed == 1 ? 4 : WB.playbackSpeed == 4 ? 12 : 1));
        list.add(new Control(TARGET_X + 66, 82, 54, BUTTON_H,
                tr("accel.rs.btn"), tr("accel.rs.btn_tip"), true,
                OritechTheme.ButtonStyle.DARK, this::openWiring));

        // Blueprint Card buttons
        boolean validWrite = usable && WB.layout.validationErrors().isEmpty();
        list.add(new Control(CARD_X + 4, 69, CARD_W - 8, 17, tr("blueprint_write_open"),
                tr("accel.astra.blueprint_tip"), validWrite, OritechTheme.ButtonStyle.DARK, this::openBlueprintBench));

        boolean hasAnchor = ProjectionController.lockedAnchorFor(true).isPresent();
        list.add(new Control(CARD_X + 7, 126, CARD_W - 14, BUTTON_H,
                tr(hasAnchor ? "blueprint_clear_btn" : "blueprint_set_btn"),
                tr(hasAnchor ? "control.blueprint_clear" : "accel.project_tip"), true,
                hasAnchor ? OritechTheme.ButtonStyle.LIGHT : OritechTheme.ButtonStyle.DARK,
                hasAnchor ? ProjectionController::clearLockedAnchor : ProjectionController::beginAccelerator));

        list.add(new Control(CARD_X + 4, POI_Y, 38, BUTTON_H, tr("blueprint_load_btn"),
                tr("control.blueprint_load"), true, OritechTheme.ButtonStyle.DARK, this::loadFromInventory));
        list.add(new Control(CARD_X + 44, POI_Y, 38, BUTTON_H, tr("blueprint_scan_btn"),
                tr("accel.scan_btn_tip"), true, OritechTheme.ButtonStyle.DARK, this::scanNearby));
        list.add(new Control(CARD_X + 4, 205, CARD_W - 8, 17, tr("blueprint_library_btn"),
                tr("control.blueprint_library"), true, OritechTheme.ButtonStyle.DARK, () -> {
                    var mc = Minecraft.getInstance();
                    mc.setScreen(new BlueprintLibraryScreen(mc.screen, true));
                }));

        return list;
    }

    private void resize(int dw, int dl) {
        var mc = Minecraft.getInstance();
        int step = mc.hasControlDown() ? 10 : mc.hasShiftDown() ? 4 : 1;
        WB.resize(WB.layout.width() + dw * step, WB.layout.length() + dl * step);
    }

    private void openBlueprintBench() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || !ClientRuntimeConfig.isAcceleratorUsable()) return;
        if (!WB.layout.validationErrors().isEmpty()) {
            cardStatus = Component.translatable(WB.layout.validationErrors().getFirst());
            cardStatusError = true;
            return;
        }
        ClientPacketDistributor.sendToServer(new OpenBlueprintBenchRequest(
                PrinterLayout.from(WB.layout),
                ProjectionController.lockedAnchorFor(true),
                WB.blueprintName));
    }

    private void loadFromInventory() {
        var mc = Minecraft.getInstance();
        if (mc.player == null) return;
        var inv = mc.player.getInventory();
        BlueprintData found = findAccelBlueprint(inv);
        if (found == null) {
            cardStatus = tr("blueprint_none_in_inv");
            cardStatusError = true;
            return;
        }
        var resolved = found.layout().resolveAcceleratorDraft();
        if (resolved == null) {
            cardStatus = tr("printer_invalid");
            cardStatusError = true;
            return;
        }
        WB.loadBlueprint(found.name(), resolved);
        cardStatus = tr("blueprint_loaded", found.name().isBlank() ? tr("blueprint_unnamed").getString() : found.name());
        cardStatusError = false;
    }

    private static BlueprintData findAccelBlueprint(Inventory inv) {
        ItemStack held = inv.getSelectedItem();
        var data = held.is(PrinterContent.BLUEPRINT.get()) ? held.get(PrinterContent.BLUEPRINT_DATA.get()) : null;
        if (data != null && data.layout().isAccelerator()) return data;
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            ItemStack st = inv.getItem(i);
            var d = st.is(PrinterContent.BLUEPRINT.get()) ? st.get(PrinterContent.BLUEPRINT_DATA.get()) : null;
            if (d != null && d.layout().isAccelerator()) return d;
        }
        return null;
    }

    private void scanNearby() {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        BlockPos center = mc.player.blockPosition();
        BlockPos found = null;
        double bestDistSq = Double.MAX_VALUE;
        for (int dy = -6; dy <= 6; dy++) {
            for (int dz = -16; dz <= 16; dz++) {
                for (int dx = -16; dx <= 16; dx++) {
                    BlockPos p = center.offset(dx, dy, dz);
                    var key = BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(p).getBlock());
                    if (key != null && AcceleratorParts.CONTROLLER_BLOCK.equals(key.toString())) {
                        double dSq = p.distSqr(center);
                        if (dSq < bestDistSq) {
                            bestDistSq = dSq;
                            found = p;
                        }
                    }
                }
            }
        }
        if (found == null) {
            cardStatus = tr("accel.scan_none");
            cardStatusError = true;
            return;
        }
        var scanned = AcceleratorWorldScanner.scan(mc.level, found, ClientRuntimeConfig.acceleratorConfig().maxGateDist());
        if (scanned.isEmpty()) {
            cardStatus = tr("accel.scan_failed");
            cardStatusError = true;
            return;
        }
        var res = scanned.get();
        WB.loadBlueprint("Accel " + res.layout().width() + "x" + res.layout().length(), res.layout());
        cardStatus = tr("accel.scanned", res.layout().width(), res.layout().length(), res.layout().totalBlocks());
        cardStatusError = false;
    }

    private boolean click(double x, double y, int button) {
        if (inPreview(x, y)) {
            if (button == 1) {
                tour.manualCamera();
                WB.resetPreviewView();
            }
            return true;
        }
        if (isSimple() && !showMaterials && !WB.designing()) {
            for (var slot : resolveFormulaSlots()) {
                if (!slot.at(x, y)) continue;
                if (button == 0 && tour.available(slot.point())) {
                    tour.moveTo(slot.point());
                } else if (button == 1 && slot.clickable() && !slot.stack().isEmpty()) {
                    JEIPlugin.showRecipe(slot.stack());
                }
                return true;
            }
        }
        if (button != 0) return false;
        for (var b : activeButtons()) {
            if (b.at(x, y)) {
                if (b.enabled()) b.action().run();
                return true;
            }
        }
        return false;
    }

    private boolean scroll(double x, double y, double dy) {
        if (dy == 0) return false;
        if (inCanvas(x, y)) {
            WB.gridZoom = Math.clamp(WB.gridZoom * (dy > 0 ? 1.15f : 1f / 1.15f), 0.5f, 4.0f);
            return true;
        }
        if (inPreview(x, y)) {
            tour.manualCamera();
            WB.previewZoom = AssemblyPreview.clampAcceleratorZoom(WB.previewZoom * (dy > 0 ? 1.18f : 1f / 1.18f));
            return true;
        }
        if (showMaterials && inReport(x, y)) {
            int visibleRows = isSimple() ? SIMPLE_LIST_ROWS : LIST_ROWS;
            int maxOff = Math.max(0, WB.layout.blockCounts().size() - visibleRows);
            WB.blockScrollOffset = Math.clamp(WB.blockScrollOffset + (dy < 0 ? 1 : -1), 0, maxOff);
            return true;
        }
        return false;
    }

    @Override
    public void getTooltip(ITooltipBuilder tooltip, double mx, double my) {
        double x = mx / scale, y = my / scale;
        boolean simple = isSimple();
        int tx = simple ? SIMPLE_TARGET_X : TARGET_X;
        int ty = simple ? SIMPLE_TARGET_Y : TARGET_Y;
        int tw = simple ? SIMPLE_TARGET_W : TARGET_W;
        int th = simple ? SIMPLE_TARGET_H : TARGET_H;
        if (!(simple && showMaterials) && x >= tx && x < tx + tw && y >= ty && y < ty + th) {
            addTargetPickerTooltip(tooltip);
            return;
        }
        if (showMaterials && inReport(x, y)) {
            int row = Math.floorDiv((int) y - (simple ? PARTS_Y : REPORT_Y) - 3, simple ? 18 : 17);
            if (row >= 0 && row < (simple ? SIMPLE_LIST_ROWS : LIST_ROWS)) {
                WB.layout.blockCounts().keySet().stream().sorted().skip(WB.blockScrollOffset + row).findFirst()
                        .ifPresent(id -> tooltip.add(BuiltInRegistries.BLOCK.getValue(Identifier.parse(id)).getName()));
            }
            return;
        }
        if (simple && !showMaterials && x >= 402 && x < 504 && y >= 54 && y < 78) {
            tooltip.add(tr("accel.astra.view_inputs"));
            return;
        }
        if (simple && !showMaterials && !tour.guiding() && !optionsOpen && y >= 102 && y < 164
                && x >= SIMPLE_REPORT_X && x < SIMPLE_REPORT_X + SIMPLE_REPORT_W && WB.simulation != null) {
            if (WB.lastDesignResult != null && WB.designStatusWarning && WB.designStatus != null) {
                tooltip.add(WB.designStatus);
            }
            if (WB.simulation.motorBufferExceeded()) tooltip.add(tr("accel.astra.feed_tip"));
            if (y >= 138) tooltip.add(tr("accel.stat.motor_tick", formatRf(WB.simulation.peakMotorRfPerTick()),
                    formatRf(ClientRuntimeConfig.acceleratorConfig().motorRfCapacity())));
            return;
        }
        if (simple && !showMaterials) {
            for (var s : resolveFormulaSlots()) {
                if (s.at(x, y) && !s.stack().isEmpty()) {
                    boolean anyItem = !WB.goalMode.isCollisionGoal() && s.point() == Point.C1;
                    Component name = anyItem ? tr("accel.astra.any") : s.stack().getHoverName();
                    if (s.highlight() && WB.goalMode != AcceleratorDesigner.GoalMode.COLLISION_RECIPE) {
                        name = tr("accel.goal." + WB.goalMode.name().toLowerCase(Locale.ROOT));
                    }
                    tooltip.add(name.copy().withStyle(ChatFormatting.WHITE));
                    Component role = s.highlight()
                            ? tr(WB.goalMode.isCollisionGoal() ? "accel.astra.output" : "accel.astra.switch")
                            : s.roleTip();
                    tooltip.add(role.copy().withStyle(ChatFormatting.AQUA));
                    if (tour.available(s.point())) tooltip.add(tr("accel.astra.focus_tip"));
                    if (s.clickable()) {
                        tooltip.add(tr("accel.astra.jei_tip").copy().withStyle(ChatFormatting.GRAY));
                    }
                    return;
                }
            }
        }
        for (var b : activeButtons()) {
            if (b.at(x, y)) {
                tooltip.add(b.tooltip());
                return;
            }
        }
        boolean inUnverifiedBadge = x >= 170 && x < 344 && y >= 2 && y < 22;
        if (inUnverifiedBadge
                && ClientRuntimeConfig.acceleratorCompatibility() == ClientRuntimeConfig.Compatibility.UNVERIFIED) {
            tooltip.add(tr("unverified_tooltip", ClientRuntimeConfig.latestCompatible()).copy().withStyle(ChatFormatting.YELLOW));
            return;
        }
        if (inCanvas(x, y)) {
            Point tag = mapHit(x, y);
            if (tag != null) {
                tooltip.add(tr(tag.tip));
                return;
            }
            int[] cell = canvasCell(x, y);
            if (cell != null) {
                var k = WB.layout.get(cell[0], cell[1]);
                Component name;
                if (k != AcceleratorParts.Kind.EMPTY) {
                    name = tr("accel.part." + k.name().toLowerCase(Locale.ROOT));
                } else {
                    String extraId = findTopExtraBlockId(cell[0], cell[1]);
                    if (extraId != null) {
                        var parsed = Identifier.tryParse(extraId);
                        if (parsed != null && BuiltInRegistries.BLOCK.containsKey(parsed)) {
                            name = BuiltInRegistries.BLOCK.getValue(parsed).getName();
                        } else {
                            name = Component.literal(extraId);
                        }
                    } else {
                        name = tr("empty");
                    }
                }
                tooltip.add(Component.empty().append(name)
                        .append(Component.literal(" (" + (cell[0] + 1) + ", " + (cell[1] + 1) + ")").withStyle(ChatFormatting.GRAY)));
                var props = cachedSolved.get(AcceleratorLayout.pack(cell[0], cell[1]));
                if (props != null && !props.isEmpty()) {
                    Component detail = describeCellProps(k, props);
                    if (detail != null) {
                        tooltip.add(detail.copy().withStyle(ChatFormatting.AQUA));
                    }
                }
                tooltip.add(tr("accel.canvas_tip").copy().withStyle(ChatFormatting.DARK_GRAY));
            }
            return;
        }
        if (inPreview(x, y)) {
            Point point = tour.hit(x, y);
            tooltip.add(tr(point == null ? "accel.preview_pan_tip" : point.tip));
            return;
        }
        if (!simple && !showMaterials && inReport(x, y) && WB.simulation != null) {
            addReportTooltip(tooltip, y);
        }
    }

    private void addTargetPickerTooltip(ITooltipBuilder tooltip) {
        var cfg = ClientRuntimeConfig.acceleratorConfig();
        int targetVal = WB.effectiveTargetSpeed();
        boolean simple = isSimple();
        String unit = WB.goalMode.isCollisionGoal() ? "J" : tr("accel.unit.ms").getString();
        if (WB.goalMode == AcceleratorDesigner.GoalMode.COLLISION_RECIPE && WB.selectedRecipe() != null) {
            var r = WB.selectedRecipe();
            String outName = itemNameShort(r.outputId()) + (r.outputCount() > 1 ? " ×" + r.outputCount() : "");
            tooltip.add(Component.literal(outName).withStyle(ChatFormatting.WHITE));
            tooltip.add(Component.literal(r.recipeId()).withStyle(ChatFormatting.DARK_GRAY));
            tooltip.add(formatInputTooltip("accel.picker.tip_input_a", r.inputAIds()));
            tooltip.add(formatInputTooltip("accel.picker.tip_input_b", r.inputBIds()));
            tooltip.add(tr("accel.picker.tip_energy",
                    String.format(Locale.ROOT, "%,d J", r.energyJoules())).copy().withStyle(ChatFormatting.GOLD));
        } else {
            tooltip.add(tr("accel.goal." + WB.goalMode.name().toLowerCase(Locale.ROOT))
                    .copy().withStyle(ChatFormatting.WHITE));
            if (WB.goalMode == AcceleratorDesigner.GoalMode.END_PORTAL
                    || WB.goalMode == AcceleratorDesigner.GoalMode.NETHER_PORTAL) {
                tooltip.add(formatInputTooltip("accel.picker.tip_input_a", WB.goalMode.fixedInputAIds()));
                tooltip.add(formatInputTooltip("accel.picker.tip_input_b", WB.goalMode.fixedInputBIds()));
                int raw = WB.goalMode == AcceleratorDesigner.GoalMode.END_PORTAL
                        ? cfg.endPortalSpeed() : cfg.netherPortalSpeed();
                tooltip.add(tr("accel.picker.tip_portal_threshold",
                        String.format(Locale.ROOT, "%,d", raw),
                        String.format(Locale.ROOT, "%,d", targetVal)).copy().withStyle(ChatFormatting.GOLD));
                tooltip.add(tr(WB.goalMode == AcceleratorDesigner.GoalMode.END_PORTAL
                        ? "accel.picker.tip_end_portal_warn" : "accel.picker.tip_nether_portal_warn")
                        .copy().withStyle(ChatFormatting.RED));
            } else if (WB.goalMode == AcceleratorDesigner.GoalMode.BLACK_HOLE) {
                tooltip.add(tr("accel.picker.tip_bh_target",
                        String.format(Locale.ROOT, "%,d", cfg.blackHoleSpeed())).copy().withStyle(ChatFormatting.YELLOW));
            } else {
                tooltip.add(tr("accel.picker.tip_energy",
                        String.format(Locale.ROOT, "%,d %s", targetVal, unit)).copy().withStyle(ChatFormatting.GOLD));
            }
        }
        tooltip.add(tr("accel.picker.open_tip").copy().withStyle(ChatFormatting.GRAY));
    }

    private static Component formatInputTooltip(String key, List<String> ids) {
        if (ids == null || ids.isEmpty()) return tr(key, "—").copy().withStyle(ChatFormatting.GRAY);
        String name = itemNameShort(ids.getFirst());
        if (ids.size() > 1) {
            name += " " + tr("accel.picker.tip_tag_more", ids.size() - 1).getString();
        }
        return tr(key, name).copy().withStyle(ChatFormatting.GRAY);
    }

    private static String itemNameShort(String itemId) {
        if (itemId == null || itemId.isBlank()) return "—";
        Identifier id = Identifier.tryParse(itemId);
        if (id != null && BuiltInRegistries.ITEM.containsKey(id)) {
            return new ItemStack(BuiltInRegistries.ITEM.getValue(id)).getHoverName().getString();
        }
        return itemId;
    }

    private static String findTopExtraBlockId(int x, int z) {
        String best = null;
        int bestY = -1;
        for (var p : WB.layout.extraPlacements()) {
            if (p.x() == x && p.z() == z && p.y() >= bestY) {
                bestY = p.y();
                best = p.blockId();
            }
        }
        return best;
    }

    private Component describeCellProps(AcceleratorParts.Kind k, Map<String, String> props) {
        String facing = props.getOrDefault("facing", "north");
        Component dirName = tr("face." + facing);
        return switch (k) {
            case RING -> {
                String bent = props.getOrDefault("bent", "0");
                yield "0".equals(bent) ? tr("accel.cell_straight", dirName) : tr("accel.cell_bent45", dirName);
            }
            case SWITCH_RING -> tr("accel.cell_switch", dirName);
            case MOTOR -> tr("accel.cell_motor", dirName);
            case SENSOR -> tr("accel.cell_sensor");
            case CONTROLLER -> tr("accel.cell_controller", dirName);
            case TACHYON_COLLECTOR -> tr("accel.cell_collector", dirName);
            default -> null;
        };
    }

    private void addReportTooltip(ITooltipBuilder tooltip, double y) {
        var sim = WB.simulation;
        int relY = (int) (y - REPORT_Y);
        int target = WB.effectiveTargetSpeed();
        if (relY < DETAIL_TOP - 2) {
            tooltip.add(detailedOutcome());
            if (sim.motorBufferExceeded()) tooltip.add(tr("accel.astra.feed_tip"));
            if (WB.designStatusWarning && WB.designStatus != null) tooltip.add(WB.designStatus);
            return;
        }
        int row = (relY - DETAIL_TOP + 2) / DETAIL_STEP;
        if ((row == 1 || row == 6)
                && WB.lastDesignResult != null && WB.lastDesignResult.timeLimitMissed()) {
            String reqSec = String.format(Locale.ROOT, "%.1f", WB.lastDesignResult.requestedMaxTicks() / 20.0);
            String gotSec = String.format(Locale.ROOT, "%.1f", sim.secondsElapsed());
            tooltip.add(tr("accel.tip.time_impossible", reqSec, gotSec).copy().withStyle(ChatFormatting.GOLD));
            tooltip.add(tr("accel.tip.time_physics").copy().withStyle(ChatFormatting.GRAY));
        } else if (row == 4) {
            long cap = ClientRuntimeConfig.acceleratorConfig().motorRfCapacity();
            tooltip.add(tr("accel.tip.motor_rf",
                    formatRf(sim.peakMotorRfPerTick()),
                    formatRf(sim.peakSingleMotorRf()),
                    formatRf(cap)).copy().withStyle(ChatFormatting.GOLD));
            if (sim.motorBufferExceeded()) {
                tooltip.add(tr("accel.tip.motor_cables").copy().withStyle(ChatFormatting.GRAY));
            }
        } else if (row == 5) {
            int triggerLvl = AcceleratorConfig.guaranteedTriggerComparator(target);
            int minSpd = AcceleratorConfig.minSpeedForComparator(triggerLvl) - 1;
            tooltip.add(tr("accel.tip.trigger_detail", triggerLvl, minSpd).copy().withStyle(ChatFormatting.AQUA));
            tooltip.add(tr("accel.tip.trigger_open_rs").copy().withStyle(ChatFormatting.GRAY));
        }
    }

    @Override
    public void tick() {
        WB.stepPlayback();
    }

    private static boolean inCanvas(double x, double y) {
        if (isSimple()) return false;
        return x >= CANVAS_X && x < CANVAS_X + CANVAS_W && y >= CANVAS_Y && y < CANVAS_Y + CANVAS_H;
    }

    private static boolean inPreview(double x, double y) {
        if (isSimple()) {
            return x >= SIMPLE_PREVIEW_X && x < SIMPLE_PREVIEW_X + SIMPLE_PREVIEW_W
                    && y >= SIMPLE_PREVIEW_Y && y < SIMPLE_PREVIEW_Y + SIMPLE_PREVIEW_H;
        }
        return x >= PREVIEW_X && x < PREVIEW_X + PREVIEW_W && y >= PREVIEW_Y && y < PREVIEW_Y + PREVIEW_H;
    }

    private static boolean inReport(double x, double y) {
        if (isSimple()) {
            return x >= SIMPLE_REPORT_X && x < SIMPLE_REPORT_X + SIMPLE_REPORT_W
                    && y >= PARTS_Y && y < PARTS_Y + PARTS_H;
        }
        return x >= REPORT_X && x < REPORT_X + REPORT_W && y >= REPORT_Y && y < REPORT_Y + REPORT_H;
    }

    private static boolean isCreative() {
        var mc = Minecraft.getInstance();
        return mc.player != null && mc.player.isCreative();
    }

    private static int countPlayerPaper() {
        var mc = Minecraft.getInstance();
        if (mc.player == null) return 0;
        int total = 0;
        var inv = mc.player.getInventory();
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            ItemStack st = inv.getItem(i);
            if (st.is(Items.PAPER)) total += st.getCount();
        }
        return total;
    }

    private static Component issueText(String issue) {
        if (issue == null || issue.isBlank()) return tr("missing_data");
        if (issue.startsWith("gui.just_enough_oritech.")) return Component.translatable(issue);
        return Component.literal(issue);
    }

    private static String formatRf(long rf) {
        if (rf >= 1_000_000_000L) return String.format(Locale.ROOT, "%.2fG RF", rf / 1e9);
        if (rf >= 1_000_000L) return String.format(Locale.ROOT, "%.2fM RF", rf / 1e6);
        if (rf >= 1_000L) return String.format(Locale.ROOT, "%.1fk RF", rf / 1e3);
        return rf + " RF";
    }

    private static String formatRfShort(long rf) {
        if (rf >= 1_000_000_000L) return String.format(Locale.ROOT, "%.1fG", rf / 1e9);
        if (rf >= 1_000_000L) return String.format(Locale.ROOT, "%.1fM", rf / 1e6);
        if (rf >= 1_000L) return String.format(Locale.ROOT, "%.0fk", rf / 1e3);
        return Long.toString(rf);
    }

    private void text(GuiGraphicsExtractor g, int x, int y, int width, Component label, int color) {
        textViewport.line(g, Minecraft.getInstance().font, label, x, y, width, color, false);
    }

    private void paragraph(GuiGraphicsExtractor g, int x, int y, int width, int rows, Component label, int color) {
        textViewport.paragraph(g, Minecraft.getInstance().font, label, x, y, width, rows, color);
    }
}
