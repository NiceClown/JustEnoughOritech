package com.justenoughoritech.client;

import com.justenoughoritech.accel.AcceleratorConfig;
import com.justenoughoritech.accel.AcceleratorDesigner;
import com.justenoughoritech.accel.AcceleratorLayout;
import com.justenoughoritech.accel.AcceleratorOrientationSolver;
import com.justenoughoritech.accel.AcceleratorParts;
import com.justenoughoritech.accel.AcceleratorRedstoneGuide;
import com.justenoughoritech.accel.AcceleratorSimulation;
import com.justenoughoritech.compat.jei.JEIPlugin;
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

import static com.justenoughoritech.client.SimulatorWidget.tr;

/**
 * Interactive JEI Particle Accelerator Simulator widget (3-column layout matching {@link SimulatorWidget}):
 * Left: pan/zoom 2D vector track editor & part palette;
 * Center: tall, spacious 3D Accelerator scene with studio-shaded blocks, beam overlay, and Auto-Design button;
 * Right: clickable scrollable Target Picker button, simulation controls, and Telemetry Summary / Material list.
 */
public final class AcceleratorSimulatorWidget implements IRecipeWidget {
    private static final int MAIN_W = 420, CARD_X = 424, CARD_Y = 18, CARD_W = 92, CARD_H = 204;
    private static final int W = CARD_X + CARD_W, H = 232;

    // Column 1 — Left subpanel: 2D track canvas + palette strip
    private static final int LEFT_X = 4, LEFT_W = 118;
    private static final int CANVAS_X = 7, CANVAS_Y = 46, CANVAS_W = 112, CANVAS_H = 112;
    private static final int PALETTE_X = 6, PALETTE_Y = 171, PALETTE_BTN = 18;

    // Column 2 — Center subpanel: large crisp 3D Accelerator scene + POI focus bar + Auto-Design trigger
    private static final int CENTER_X = 125, CENTER_W = 158;
    private static final int PREVIEW_X = 129, PREVIEW_Y = 46, PREVIEW_W = 150, PREVIEW_H = 141;
    private static final int POI_Y = 190, POI_H = 13;

    // Column 3 — Right subpanel: scrollable Target Picker button + controls + summary / materials
    private static final int RIGHT_X = 286, RIGHT_W = 130;
    private static final int TARGET_X = 290, TARGET_Y = 41, TARGET_W = 122, TARGET_H = 18;
    private static final int REPORT_X = 290, REPORT_Y = 95, REPORT_W = 122, REPORT_H = 129;
    private static final int LIST_ROWS = 7;

    private static final AcceleratorWorkbench WB = AcceleratorWorkbench.INSTANCE;

    private static Viewport viewport;
    private static Viewport previewDrag;
    private static int previewDragButton = -1;
    private static Viewport panDrag;
    private static Viewport paintDrag;
    private static int paintDragButton = -1;

    private final float scale;
    private final TextViewport textViewport = new TextViewport();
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
                drawPanels(graphics);
                for (var b : buttons()) b.draw(graphics, textViewport, mouseX / scale, mouseY / scale);
                drawPaletteIcons(graphics);
                drawTargetPickerOverlay(graphics);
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
                    WB.goalMode == AcceleratorDesigner.GoalMode.COLLISION_RECIPE,
                    ClientRuntimeConfig.acceleratorConfig());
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
                    WB.focusPreviewOn(cell[0], cell[1], Math.max(2.6f, WB.previewZoom));
                }
                event.setCanceled(true);
                return;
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
            previewDrag = view;
            previewDragButton = btn;
            event.setCanceled(true);
            return;
        }
        if (view.widget().click(x, y, btn)) event.setCanceled(true);
    }

    static void handleRelease(ScreenEvent.MouseButtonReleased.Pre event) {
        boolean handled = false;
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
                int vpW = Math.max(8, Math.round((PREVIEW_W - 2) * previewDrag.scaleX()));
                int vpH = Math.max(8, Math.round((PREVIEW_H - 2) * previewDrag.scaleY()));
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
        if (event.getScreen().getFocused() instanceof EditBox) return;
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

    private void drawPanels(GuiGraphicsExtractor g) {
        OritechTheme.panel(g, 0, 0, MAIN_W, H);
        OritechTheme.headerBar(g, 1, 1, MAIN_W - 2, 25);

        // 3 balanced subpanels mirroring Reactor SimulatorWidget
        OritechTheme.subPanel(g, LEFT_X, 28, LEFT_W, 200);
        OritechTheme.subPanel(g, CENTER_X, 28, CENTER_W, 200);
        OritechTheme.subPanel(g, RIGHT_X, 28, RIGHT_W, 200);

        // Header title & status badge
        text(g, 6, 4, 152, Component.translatable("jei.just_enough_oritech.accelerator.title"), OritechTheme.TEXT_LIGHT);
        var compat = ClientRuntimeConfig.acceleratorCompatibility();
        var snapshot = ClientRuntimeConfig.snapshot();
        Component status = switch (compat) {
            case WAITING -> tr("waiting");
            case VERIFIED -> Component.literal(snapshot.oritechVersion());
            case UNVERIFIED -> tr("unverified_badge", snapshot.oritechVersion());
            case INCOMPATIBLE -> tr("incompatible", issueText(ClientRuntimeConfig.acceleratorRuntimeIssue()));
        };
        int statusColor = switch (compat) {
            case VERIFIED -> OritechTheme.STATUS_OK;
            case UNVERIFIED -> OritechTheme.STATUS_WARN;
            default -> OritechTheme.STATUS_ALERT;
        };
        text(g, 240, 4, 174, status, statusColor);

        // Header subtitle bar
        text(g, 6, 15, 226,
                tr("accel.size_summary", WB.layout.width(), WB.layout.length(),
                        WB.layout.count(AcceleratorParts.Kind.MOTOR), WB.layout.totalBlocks()),
                OritechTheme.TEXT_MUTED);
        text(g, 240, 15, 174,
                tr("accel.bend_mode_short",
                        ClientRuntimeConfig.acceleratorConfig().bendTripleMin() ? "3·min+max" : "a+b",
                        ClientRuntimeConfig.acceleratorConfig().maxGateDist()),
                OritechTheme.CYAN_BRIGHT);

        drawCanvas(g);
        drawCenterScene(g);
        drawRightPanel(g, compat);
        drawBlueprintCard(g);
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

        // Crisp high-contrast pins + outlined inward 3x5 micro-tags (C1, C2, S, SW) with clean ring clearance
        if (guide != null) {
            float midPxX = ox + w * 0.5f * cellPx;
            float midPxY = oz + l * 0.5f * cellPx;
            if (guide.hasSensor()) {
                drawKeyPin(g, ox, oz, cellPx, guide.sensorCell(), 0xFF9E8CFF, 0xFF231B45);
                drawMicroTag(g, ox, oz, cellPx, guide.sensorCell(), midPxX, midPxY, false, "S", 0xFFE2DCFF, 0xCC7E6CE6);
            }
            if (guide.hasSwitchRing()) {
                drawKeyPin(g, ox, oz, cellPx, guide.switchRingCell(), 0xFFFF5C8A, 0xFF3B0C1C);
                drawMicroTag(g, ox, oz, cellPx, guide.switchRingCell(), midPxX, midPxY, false, "SW", 0xFFFFB8CE, 0xCCE83A6F);
            }
            if (guide.hasController1()) {
                drawControllerPin(g, ox, oz, cellPx, guide.controller1(), 0xFFFF6E4A);
                drawMicroTag(g, ox, oz, cellPx, guide.controller1().cell(), midPxX, midPxY, true, "C1", 0xFFFFAA91, 0xCCD95838);
            }
            if (guide.hasController2()) {
                drawControllerPin(g, ox, oz, cellPx, guide.controller2(), 0xFFFFB24A);
                drawMicroTag(g, ox, oz, cellPx, guide.controller2().cell(), midPxX, midPxY, true, "C2", 0xFFFFDA99, 0xCCD99336);
            }
        }

        // Failure / collision highlights + live 2D particle dots
        var sim = WB.simulation;
        if (sim != null) {
            if (sim.failureCell() != null) {
                drawMarker(g, ox, oz, cellPx, sim.failureCell(), 0xFFFF3B42);
            }
            if (sim.collisionCell() != null) {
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

        // Active part readout & bottom hint
        Component partShort = tr("accel.part_short." + WB.selectedPart.name().toLowerCase(Locale.ROOT));
        text(g, LEFT_X + 3, 160, LEFT_W - 6, tr("accel.selected_part", partShort), OritechTheme.TEXT_DARK);
        text(g, LEFT_X + 3, 212, LEFT_W - 6, tr("accel.canvas_hint"), OritechTheme.TEXT_DARK_MUTED);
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
                              float midPxX, float midPxY, boolean outsideTrack, String label, int fg, int border) {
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
        text(g, CENTER_X + 4, 33, 66, tr("accel.scene_title"), OritechTheme.TEXT_DARK);
        OritechTheme.inset(g, PREVIEW_X, PREVIEW_Y, PREVIEW_W, PREVIEW_H);
        if (!cachedPlacements.isEmpty()) {
            var markers = buildPreviewMarkers();
            AssemblyPreview.BeamOverlay overlay;
            if (WB.showBeam3d) {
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
            AssemblyPreview.drawAccelerator(g, cachedPlacements,
                    WB.layout.width(), WB.layout.length(),
                    WB.previewOrientation, WB.previewZoom,
                    WB.previewPanX, WB.previewPanZ,
                    PREVIEW_X + 1, PREVIEW_Y + 1, PREVIEW_W - 2, PREVIEW_H - 2,
                    overlay);
            // Advance stratum so the HUD hint strip + zoom readout always composite IN FRONT of the PiP texture!
            g.nextStratum();
            int hudTop = PREVIEW_Y + PREVIEW_H - 14;
            g.fill(PREVIEW_X + 1, hudTop, PREVIEW_X + PREVIEW_W - 1, PREVIEW_Y + PREVIEW_H - 1, 0xC814181E);
            g.fill(PREVIEW_X + 1, hudTop, PREVIEW_X + PREVIEW_W - 1, hudTop + 1, 0x553A4452);
            String zoomStr = String.format(Locale.ROOT, "%.1fx", WB.previewZoom);
            int zoomW = Minecraft.getInstance().font.width(zoomStr);
            int hudTextY = hudTop + 3;
            text(g, PREVIEW_X + 4, hudTextY, PREVIEW_W - 12 - zoomW,
                    tr("accel.preview_hud_hint"), OritechTheme.TEXT_MUTED);
            text(g, PREVIEW_X + PREVIEW_W - 4 - zoomW, hudTextY, zoomW + 2,
                    Component.literal(zoomStr), OritechTheme.CYAN_BRIGHT);
        } else {
            paragraph(g, PREVIEW_X + 8, PREVIEW_Y + 54, PREVIEW_W - 16, 4,
                    tr("accel.empty_canvas"), OritechTheme.TEXT_MUTED);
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
            if (sim.collisionCell() != null) {
                BlockPos col = sim.collisionCell();
                markers.add(new float[]{ col.getX(), col.getZ(), Float.intBitsToFloat(0xFFFFE45C) });
            }
        }
        return markers;
    }

    private void drawRightPanel(GuiGraphicsExtractor g, ClientRuntimeConfig.Compatibility compat) {
        text(g, TARGET_X, 31, TARGET_W, tr("accel.target_label"), OritechTheme.TEXT_DARK);
        OritechTheme.inset(g, REPORT_X, REPORT_Y, REPORT_W, REPORT_H);

        if (showMaterials) {
            drawMaterialList(g);
            return;
        }
        drawTelemetryReport(g, compat);
    }

    private void drawMaterialList(GuiGraphicsExtractor g) {
        var counts = WB.layout.blockCounts().entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).toList();
        int maxOff = Math.max(0, counts.size() - LIST_ROWS);
        WB.blockScrollOffset = Math.clamp(WB.blockScrollOffset, 0, maxOff);
        if (counts.isEmpty()) {
            text(g, REPORT_X + 6, REPORT_Y + 8, REPORT_W - 12, tr("empty"), OritechTheme.TEXT_MUTED);
            return;
        }
        int rowRight = maxOff > 0 ? REPORT_X + REPORT_W - 7 : REPORT_X + REPORT_W - 2;
        for (int r = 0; r < LIST_ROWS && WB.blockScrollOffset + r < counts.size(); r++) {
            var e = counts.get(WB.blockScrollOffset + r);
            int ry = REPORT_Y + 3 + r * 17;
            var blk = BuiltInRegistries.BLOCK.getValue(Identifier.parse(e.getKey()));
            g.fakeItem(new ItemStack(blk), REPORT_X + 3, ry);
            String num = Integer.toString(e.getValue());
            int nw = Minecraft.getInstance().font.width(num);
            int textW = Math.max(20, (rowRight - nw - 6) - (REPORT_X + 21));
            text(g, REPORT_X + 21, ry + 4, textW, blk.getName(), OritechTheme.TEXT_LIGHT);
            text(g, rowRight - 3 - nw, ry + 4, nw + 2, Component.literal(num), OritechTheme.ORANGE_BRIGHT);
        }
        if (maxOff > 0) {
            int sx = REPORT_X + REPORT_W - 5;
            int sh = REPORT_H - 6;
            int thumb = Math.max(12, sh * LIST_ROWS / counts.size());
            int sy = REPORT_Y + 3 + (sh - thumb) * WB.blockScrollOffset / maxOff;
            g.fill(sx, REPORT_Y + 3, sx + 3, REPORT_Y + 3 + sh, 0xFF14161A);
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
        boolean ok = sim.isSuccess(target);
        Component outcome = switch (sim.status()) {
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
        int outcomeColor = ok ? OritechTheme.STATUS_OK
                : (sim.status() == AcceleratorSimulation.Status.COLLIDED ? OritechTheme.STATUS_WARN : OritechTheme.STATUS_ALERT);

        int y = REPORT_Y + 5;
        text(g, tx, y, tw, outcome, outcomeColor);
        y += 13;
        String unit = WB.goalMode == AcceleratorDesigner.GoalMode.COLLISION_RECIPE ? "J" : tr("accel.unit.ms").getString();
        text(g, tx, y, tw, tr("accel.stat.target", target, unit), OritechTheme.CYAN_BRIGHT);
        y += 12;
        text(g, tx, y, tw, tr("accel.stat.peak_laps", sim.peakSpeed(), sim.lapsCompleted()), OritechTheme.TEXT_LIGHT);
        y += 12;
        boolean timeWarn = WB.lastDesignResult != null && WB.lastDesignResult.timeLimitMissed();
        text(g, tx, y, tw, tr("accel.stat.time",
                String.format(Locale.ROOT, "%.1f", sim.secondsElapsed()), sim.ticksElapsed()),
                timeWarn ? OritechTheme.STATUS_WARN : OritechTheme.TEXT_LIGHT);
        y += 12;
        text(g, tx, y, tw, tr("accel.stat.rf", formatRf(sim.totalMotorRf())), OritechTheme.ORANGE_BRIGHT);
        y += 12;
        text(g, tx, y, tw, tr("accel.stat.rf_tick", formatRf((long) Math.round(sim.averageRfPerTick()))),
                OritechTheme.TEXT_MUTED);
        y += 12;
        long cap = ClientRuntimeConfig.acceleratorConfig().motorRfCapacity();
        boolean tickOverload = sim.singleTickMotorOverload(cap);
        int motorCol = tickOverload ? OritechTheme.STATUS_ALERT
                : (sim.motorBufferExceeded() ? OritechTheme.STATUS_WARN : OritechTheme.TEXT_MUTED);
        text(g, tx, y, tw, tr("accel.stat.motor_tick", formatRfShort(sim.peakMotorRfPerTick()), formatRfShort(cap)), motorCol);
        y += 12;
        int triggerLvl = AcceleratorConfig.guaranteedTriggerComparator(target);
        int triggerMin = AcceleratorConfig.minSpeedForComparator(triggerLvl) - 1;
        text(g, tx, y, tw, tr("accel.stat.trigger", triggerLvl, triggerMin), OritechTheme.CYAN_BRIGHT);
        y += 12;
        if (WB.designStatus != null) {
            int stCol = WB.designStatusWarning ? OritechTheme.STATUS_WARN : OritechTheme.STATUS_OK;
            text(g, tx, y, tw, WB.designStatus, stCol);
        } else {
            text(g, tx, y, tw, tr("accel.stat.tachyon", formatRf(sim.estimatedTachyonRf())),
                    sim.estimatedTachyonRf() > 0 ? OritechTheme.STATUS_OK : OritechTheme.TEXT_MUTED);
        }
        // Subtle 10th line if space permits and designStatus replaced tachyon line
        if (WB.designStatus != null && sim.estimatedTachyonRf() > 0) {
            text(g, tx, y + 12, tw, tr("accel.stat.tachyon", formatRf(sim.estimatedTachyonRf())), OritechTheme.STATUS_OK);
        }
    }

    private void drawTargetPickerOverlay(GuiGraphicsExtractor g) {
        int targetVal = WB.effectiveTargetSpeed();
        if (WB.goalMode == AcceleratorDesigner.GoalMode.COLLISION_RECIPE && WB.selectedRecipe() != null) {
            var recipe = WB.selectedRecipe();
            Identifier id = Identifier.tryParse(recipe.outputId());
            if (id != null && BuiltInRegistries.ITEM.containsKey(id)) {
                var stack = new ItemStack(BuiltInRegistries.ITEM.getValue(id));
                g.fakeItem(stack, TARGET_X + 3, TARGET_Y + 1);
                text(g, TARGET_X + 21, TARGET_Y + 5, TARGET_W - 33,
                        Component.literal(stack.getHoverName().getString() + " (" + recipe.energyJoules() + " J)"),
                        OritechTheme.TEXT_LIGHT);
            } else {
                text(g, TARGET_X + 5, TARGET_Y + 5, TARGET_W - 17,
                        Component.literal(recipe.outputId() + " (" + recipe.energyJoules() + " J)"),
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
            if (!icon.isEmpty()) g.fakeItem(icon, TARGET_X + 3, TARGET_Y + 1);
            Component label = tr("accel.goal." + WB.goalMode.name().toLowerCase(Locale.ROOT));
            text(g, TARGET_X + 21, TARGET_Y + 5, TARGET_W - 33,
                    Component.literal(label.getString() + " (" + targetVal + ")"),
                    OritechTheme.CYAN_BRIGHT);
        }
        text(g, TARGET_X + TARGET_W - 10, TARGET_Y + 5, 8, Component.literal("▾"), OritechTheme.ORANGE_BRIGHT);
    }

    private void drawBlueprintCard(GuiGraphicsExtractor g) {
        boolean creative = isCreative();
        int paperCount = countPlayerPaper();

        OritechTheme.panel(g, CARD_X, CARD_Y, CARD_W, CARD_H);
        OritechTheme.headerBar(g, CARD_X + 1, CARD_Y + 1, CARD_W - 2, 16);
        text(g, CARD_X + 5, CARD_Y + 4, CARD_W - 10, tr("blueprint_card"), OritechTheme.TEXT_LIGHT);

        Component activeName = WB.blueprintName.isBlank() ? tr("blueprint_unnamed") : Component.literal(WB.blueprintName);
        text(g, CARD_X + 5, CARD_Y + 21, CARD_W - 10, activeName,
                WB.blueprintName.isBlank() ? OritechTheme.TEXT_DARK_MUTED : OritechTheme.TEXT_DARK);

        Component supply = creative ? tr("blueprint_creative")
                : paperCount > 0 ? tr("blueprint_paper_count", paperCount) : tr("blueprint_no_paper");
        int supplyColor = creative ? OritechTheme.STATUS_OK_DARK
                : paperCount > 0 ? OritechTheme.TEXT_DARK_MUTED : OritechTheme.STATUS_ALERT_DARK;
        text(g, CARD_X + 5, CARD_Y + 56, CARD_W - 10, supply, supplyColor);

        int boxY = CARD_Y + 72;
        OritechTheme.inset(g, CARD_X + 4, boxY, CARD_W - 8, 56);
        var anchorOpt = ProjectionController.lockedAnchorFor(true);
        if (anchorOpt.isPresent()) {
            var a = anchorOpt.get();
            text(g, CARD_X + 7, boxY + 4, CARD_W - 14, tr("blueprint_pos_locked"), OritechTheme.STATUS_OK);
            text(g, CARD_X + 7, boxY + 14, CARD_W - 14,
                    Component.literal(a.origin().getX() + "," + a.origin().getY() + "," + a.origin().getZ()),
                    OritechTheme.TEXT_LIGHT);
            text(g, CARD_X + 7, boxY + 24, CARD_W - 14,
                    tr("blueprint_rot_deg", BlueprintData.rotationDegrees(a.rotation())), OritechTheme.TEXT_MUTED);
        } else {
            paragraph(g, CARD_X + 7, boxY + 5, CARD_W - 14, 3, tr("accel.ghost_auto_hint"), OritechTheme.TEXT_MUTED);
        }

        int msgY = CARD_Y + 132;
        var errors = WB.layout.validationErrors();
        if (cardStatus != null) {
            paragraph(g, CARD_X + 5, msgY, CARD_W - 10, 3, cardStatus,
                    cardStatusError ? OritechTheme.STATUS_ALERT_DARK : OritechTheme.STATUS_OK_DARK);
        } else if (!errors.isEmpty()) {
            paragraph(g, CARD_X + 5, msgY, CARD_W - 10, 3, Component.translatable(errors.getFirst()),
                    OritechTheme.STATUS_ALERT_DARK);
        } else {
            paragraph(g, CARD_X + 5, msgY, CARD_W - 10, 3, tr("blueprint_card_bench_hint"), OritechTheme.TEXT_DARK_MUTED);
        }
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

    private List<Control> buttons() {
        var list = new ArrayList<Control>();

        // Header mode switcher pill
        list.add(new Control(162, 3, 74, 12, tr("switch_to_reactor"), tr("control.switch_to_reactor"),
                true, OritechTheme.ButtonStyle.ORANGE, JEIPlugin::openSimulator));

        // Column 1 (Left) toolbar: W-, W+, L-, L+, Sym
        list.add(new Control(7, 31, 18, 13, Component.literal("W-"), tr("control.width_minus"), true,
                OritechTheme.ButtonStyle.DARK, () -> resize(-2, 0)));
        list.add(new Control(26, 31, 18, 13, Component.literal("W+"), tr("control.width_plus"), true,
                OritechTheme.ButtonStyle.DARK, () -> resize(2, 0)));
        list.add(new Control(46, 31, 18, 13, Component.literal("L-"), tr("control.length_minus"), true,
                OritechTheme.ButtonStyle.DARK, () -> resize(0, -2)));
        list.add(new Control(65, 31, 18, 13, Component.literal("L+"), tr("control.length_plus"), true,
                OritechTheme.ButtonStyle.DARK, () -> resize(0, 2)));

        Component symLbl = switch (WB.symmetry) {
            case OFF -> tr("symmetry.off");
            case X -> tr("symmetry.x");
            case Z -> tr("symmetry.z");
            case QUAD -> tr("symmetry.quad");
        };
        list.add(new Control(85, 31, 34, 13, symLbl,
                tr("control.symmetry", WB.symmetry == AcceleratorWorkbench.Symmetry.OFF ? tr("none") : symLbl),
                true, WB.symmetry == AcceleratorWorkbench.Symmetry.OFF ? OritechTheme.ButtonStyle.DARK : OritechTheme.ButtonStyle.GREEN,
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
        list.add(new Control(7, 192, 24, 14, Component.literal("↶"), tr("accel.undo"),
                WB.canUndo(), OritechTheme.ButtonStyle.DARK, WB::undo));
        list.add(new Control(33, 192, 24, 14, Component.literal("↷"), tr("accel.redo"),
                WB.canRedo(), OritechTheme.ButtonStyle.DARK, WB::redo));
        list.add(new Control(59, 192, 28, 14, Component.literal("1:1"), tr("accel.reset_view"), true,
                OritechTheme.ButtonStyle.DARK, () -> {
                    WB.gridZoom = 1.0f;
                    WB.panX = 0f;
                    WB.panZ = 0f;
                    WB.resetPreviewView();
                }));
        list.add(new Control(89, 192, 30, 14, Component.literal("✕"), tr("accel.clear"),
                true, OritechTheme.ButtonStyle.RED, WB::clearLayout));

        // Column 2 (Center) 3D scene header controls + Quick-Focus POI Bar + bottom Auto-Design button
        list.add(new Control(197, 31, 54, 13,
                tr(WB.showBeam3d ? "accel.beam_on" : "accel.beam_off"), tr("accel.beam_tip"), true,
                WB.showBeam3d ? OritechTheme.ButtonStyle.GREEN : OritechTheme.ButtonStyle.DARK,
                () -> WB.showBeam3d = !WB.showBeam3d));
        list.add(new Control(253, 31, 26, 13, Component.literal("1:1"), tr("accel.reset_view"), true,
                OritechTheme.ButtonStyle.DARK, WB::resetPreviewView));

        var guide = cachedGuide;
        list.add(new Control(PREVIEW_X, POI_Y, 34, POI_H, tr("accel.poi.fit"), tr("accel.poi.fit_tip"),
                true, OritechTheme.ButtonStyle.DARK, WB::resetPreviewView));
        list.add(new Control(PREVIEW_X + 36, POI_Y, 27, POI_H, Component.literal("C1"), tr("accel.poi.c1_tip"),
                guide != null && guide.hasController1(), OritechTheme.ButtonStyle.DARK, () -> {
                    if (cachedGuide != null && cachedGuide.hasController1()) {
                        BlockPos c = cachedGuide.controller1().cell();
                        WB.focusPreviewOn(c.getX(), c.getZ(), 3.4f);
                    }
                }));
        list.add(new Control(PREVIEW_X + 65, POI_Y, 27, POI_H, Component.literal("C2"), tr("accel.poi.c2_tip"),
                guide != null && guide.hasController2(), OritechTheme.ButtonStyle.DARK, () -> {
                    if (cachedGuide != null && cachedGuide.hasController2()) {
                        BlockPos c = cachedGuide.controller2().cell();
                        WB.focusPreviewOn(c.getX(), c.getZ(), 3.4f);
                    }
                }));
        list.add(new Control(PREVIEW_X + 94, POI_Y, 26, POI_H, Component.literal("S"), tr("accel.poi.sensor_tip"),
                guide != null && guide.hasSensor(), OritechTheme.ButtonStyle.DARK, () -> {
                    if (cachedGuide != null && cachedGuide.hasSensor()) {
                        BlockPos s = cachedGuide.sensorCell();
                        WB.focusPreviewOn(s.getX(), s.getZ(), 3.4f);
                    }
                }));
        list.add(new Control(PREVIEW_X + 122, POI_Y, 28, POI_H, Component.literal("SW"), tr("accel.poi.switch_tip"),
                guide != null && guide.hasSwitchRing(), OritechTheme.ButtonStyle.DARK, () -> {
                    if (cachedGuide != null && cachedGuide.hasSwitchRing()) {
                        BlockPos sw = cachedGuide.switchRingCell();
                        WB.focusPreviewOn(sw.getX(), sw.getZ(), 3.4f);
                    }
                }));

        boolean usable = ClientRuntimeConfig.isAcceleratorUsable();
        list.add(new Control(PREVIEW_X, 206, PREVIEW_W, 18, tr("auto"), tr("accel.auto.open_tip"),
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
        list.add(new Control(TARGET_X, 62, 68, 14,
                tr("accel.inject." + WB.injectionMode.name().toLowerCase(Locale.ROOT)),
                tr("accel.inject_tip"), true, OritechTheme.ButtonStyle.DARK, WB::cycleInjectionMode));
        list.add(new Control(TARGET_X + 70, 62, 52, 14,
                tr(showMaterials ? "accel.stats_btn" : "blocks"), tr("control.blocks"), true,
                showMaterials ? OritechTheme.ButtonStyle.ORANGE : OritechTheme.ButtonStyle.DARK,
                () -> showMaterials = !showMaterials));

        // Column 3 Controls Row 2: Run/Pause + Speed + Redstone Setup Assistant!
        list.add(new Control(TARGET_X, 78, 41, 14,
                tr(WB.playing ? "pause" : "run"), tr(WB.playing ? "control.pause" : "control.run"),
                usable, WB.playing ? OritechTheme.ButtonStyle.GREEN : OritechTheme.ButtonStyle.DARK,
                () -> {
                    WB.playing = !WB.playing;
                    if (WB.playing && WB.simulation == null) WB.resimulate();
                }));
        list.add(new Control(TARGET_X + 42, 78, 23, 14,
                Component.literal(WB.playbackSpeed + "x"), tr("accel.speed_tip"), true,
                OritechTheme.ButtonStyle.DARK,
                () -> WB.playbackSpeed = WB.playbackSpeed == 1 ? 4 : WB.playbackSpeed == 4 ? 12 : 1));
        list.add(new Control(TARGET_X + 66, 78, 56, 14,
                tr("accel.rs.btn"), tr("accel.rs.btn_tip"), true,
                OritechTheme.ButtonStyle.ORANGE, () -> {
                    var mc = Minecraft.getInstance();
                    mc.setScreen(new AcceleratorRedstoneScreen(mc.screen));
                }));

        // Blueprint Card buttons
        boolean validWrite = usable && WB.layout.validationErrors().isEmpty();
        list.add(new Control(CARD_X + 6, CARD_Y + 34, CARD_W - 12, 18, tr("blueprint_write_open"),
                tr("control.blueprint_bench"), validWrite, OritechTheme.ButtonStyle.ORANGE, this::openBlueprintBench));

        boolean hasAnchor = ProjectionController.lockedAnchorFor(true).isPresent();
        list.add(new Control(CARD_X + 7, CARD_Y + 109, CARD_W - 14, 14,
                tr(hasAnchor ? "blueprint_clear_btn" : "blueprint_set_btn"),
                tr(hasAnchor ? "control.blueprint_clear" : "accel.project_tip"), true,
                hasAnchor ? OritechTheme.ButtonStyle.GREEN : OritechTheme.ButtonStyle.DARK,
                hasAnchor ? ProjectionController::clearLockedAnchor : ProjectionController::beginAccelerator));

        list.add(new Control(CARD_X + 4, CARD_Y + 165, 41, 15, tr("blueprint_load_btn"),
                tr("control.blueprint_load"), true, OritechTheme.ButtonStyle.DARK, this::loadFromInventory));
        list.add(new Control(CARD_X + 47, CARD_Y + 165, 41, 15, tr("blueprint_scan_btn"),
                tr("accel.scan_btn_tip"), true, OritechTheme.ButtonStyle.DARK, this::scanNearby));
        list.add(new Control(CARD_X + 4, CARD_Y + 183, CARD_W - 8, 15, tr("blueprint_library_btn"),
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
            if (button == 1) WB.resetPreviewView();
            return true;
        }
        if (button != 0) return false;
        for (var b : buttons()) {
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
            WB.previewZoom = AssemblyPreview.clampAcceleratorZoom(WB.previewZoom * (dy > 0 ? 1.18f : 1f / 1.18f));
            return true;
        }
        if (showMaterials && inReport(x, y)) {
            int maxOff = Math.max(0, WB.layout.blockCounts().size() - LIST_ROWS);
            WB.blockScrollOffset = Math.clamp(WB.blockScrollOffset + (dy < 0 ? 1 : -1), 0, maxOff);
            return true;
        }
        return false;
    }

    @Override
    public void getTooltip(ITooltipBuilder tooltip, double mx, double my) {
        double x = mx / scale, y = my / scale;
        for (var b : buttons()) {
            if (b.at(x, y)) {
                tooltip.add(b.tooltip());
                return;
            }
        }
        if (x >= 240 && x < 416 && y >= 2 && y < 14
                && ClientRuntimeConfig.acceleratorCompatibility() == ClientRuntimeConfig.Compatibility.UNVERIFIED) {
            tooltip.add(tr("unverified_tooltip", ClientRuntimeConfig.latestCompatible()).copy().withStyle(ChatFormatting.YELLOW));
            return;
        }
        if (inCanvas(x, y)) {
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
            tooltip.add(tr("accel.preview_pan_tip"));
            return;
        }
        if (!showMaterials && inReport(x, y) && WB.simulation != null) {
            addReportTooltip(tooltip, y);
        }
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
        if (((relY >= 40 && relY < 54) || (relY >= 101 && relY < 115))
                && WB.lastDesignResult != null && WB.lastDesignResult.timeLimitMissed()) {
            String reqSec = String.format(Locale.ROOT, "%.1f", WB.lastDesignResult.requestedMaxTicks() / 20.0);
            String gotSec = String.format(Locale.ROOT, "%.1f", sim.secondsElapsed());
            tooltip.add(tr("accel.tip.time_impossible", reqSec, gotSec).copy().withStyle(ChatFormatting.GOLD));
            tooltip.add(tr("accel.tip.time_physics").copy().withStyle(ChatFormatting.GRAY));
        } else if (relY >= 76 && relY < 90) {
            long cap = ClientRuntimeConfig.acceleratorConfig().motorRfCapacity();
            tooltip.add(tr("accel.tip.motor_rf",
                    formatRf(sim.peakMotorRfPerTick()),
                    formatRf(sim.peakSingleMotorRf()),
                    formatRf(cap)).copy().withStyle(ChatFormatting.GOLD));
            if (sim.motorBufferExceeded()) {
                tooltip.add(tr("accel.tip.motor_cables").copy().withStyle(ChatFormatting.GRAY));
            }
        } else if (relY >= 89 && relY < 101) {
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
        return x >= CANVAS_X && x < CANVAS_X + CANVAS_W && y >= CANVAS_Y && y < CANVAS_Y + CANVAS_H;
    }

    private static boolean inPreview(double x, double y) {
        return x >= PREVIEW_X && x < PREVIEW_X + PREVIEW_W && y >= PREVIEW_Y && y < PREVIEW_Y + PREVIEW_H;
    }

    private static boolean inReport(double x, double y) {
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
