package com.justenoughoritech.client;

import com.justenoughoritech.accel.AcceleratorDesigner;
import com.justenoughoritech.accel.AcceleratorLayout;
import com.justenoughoritech.accel.AcceleratorOrientationSolver;
import com.justenoughoritech.accel.AcceleratorParts;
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

    // Column 2 — Center subpanel: large crisp 3D Accelerator scene + Auto-Design trigger
    private static final int CENTER_X = 125, CENTER_W = 158;
    private static final int PREVIEW_X = 129, PREVIEW_Y = 46, PREVIEW_W = 150, PREVIEW_H = 156;

    // Column 3 — Right subpanel: scrollable Target Picker button + controls + summary / materials
    private static final int RIGHT_X = 286, RIGHT_W = 130;
    private static final int TARGET_X = 290, TARGET_Y = 41, TARGET_W = 122, TARGET_H = 18;
    private static final int REPORT_X = 290, REPORT_Y = 95, REPORT_W = 122, REPORT_H = 129;
    private static final int LIST_ROWS = 7;

    private static final AcceleratorWorkbench WB = AcceleratorWorkbench.INSTANCE;

    private static Viewport viewport;
    private static Viewport previewDrag;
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
        if (previewRevision == WB.revision()) return;
        previewRevision = WB.revision();
        int maxDist = ClientRuntimeConfig.acceleratorConfig().maxGateDist();
        cachedPlacements = WB.layout.placements(Rotation.NONE, Mirror.NONE, maxDist);
        cachedSolved = WB.layout.solvedPropertiesMap(maxDist);
        cachedBeamSegments = buildBeamSegments(WB.layout, cachedSolved, maxDist);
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
        if (previewDrag != null && previewDrag.screen() != event.getScreen()) previewDrag = null;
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
        if (inCanvas(x, y)) {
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
        if (btn == 0 && inPreview(x, y)) {
            previewDrag = view;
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
        if (previewDrag != null && event.getButton() == 0) {
            if (previewDrag.screen() == event.getScreen()) handled = true;
            previewDrag = null;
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
        if (previewDrag != null && previewDrag.screen() == event.getScreen() && event.getMouseButton() == 0) {
            AssemblyPreview.orbit(WB.previewOrientation, event.getDragX(), event.getDragY());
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

                AcceleratorParts.Kind k = WB.layout.get(x, z);
                int bg = ((x + z) & 1) == 0 ? 0xFF282E36 : 0xFF232930;
                g.fill(x0, y0, x1, y1, bg);
                if (k == AcceleratorParts.Kind.EMPTY) continue;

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

        // Active part readout & bottom hint
        Component partShort = tr("accel.part_short." + WB.selectedPart.name().toLowerCase(Locale.ROOT));
        text(g, LEFT_X + 3, 160, LEFT_W - 6, tr("accel.selected_part", partShort), OritechTheme.TEXT_DARK);
        text(g, LEFT_X + 3, 212, LEFT_W - 6, tr("accel.canvas_hint"), OritechTheme.TEXT_DARK_MUTED);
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
            g.fill(cx, y0 + 1, cx + 1, y1 - 1, 0xFF102A1A);
            g.fill(x0 + 1, cy, x1 - 1, cy + 1, 0xFF102A1A);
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
        text(g, CENTER_X + 4, 33, 74, tr("accel.scene_title"), OritechTheme.TEXT_DARK);
        OritechTheme.inset(g, PREVIEW_X, PREVIEW_Y, PREVIEW_W, PREVIEW_H);
        if (!cachedPlacements.isEmpty()) {
            AssemblyPreview.BeamOverlay overlay = null;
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
                overlay = new AssemblyPreview.BeamOverlay(cachedBeamSegments, particles);
            }
            AssemblyPreview.drawAccelerator(g, cachedPlacements,
                    WB.layout.width(), WB.layout.length(),
                    WB.previewOrientation, WB.previewZoom,
                    PREVIEW_X + 1, PREVIEW_Y + 1, PREVIEW_W - 2, PREVIEW_H - 2,
                    overlay);
        } else {
            paragraph(g, PREVIEW_X + 8, PREVIEW_Y + 60, PREVIEW_W - 16, 4,
                    tr("accel.empty_canvas"), OritechTheme.TEXT_MUTED);
        }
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
        int tx = REPORT_X + 5;
        int tw = REPORT_W - 10;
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
        String unit = WB.goalMode == AcceleratorDesigner.GoalMode.COLLISION_RECIPE ? "J" : "m/s";
        text(g, tx, y, tw, tr("accel.stat.target", target, unit), OritechTheme.CYAN_BRIGHT);
        y += 12;
        text(g, tx, y, tw, tr("accel.stat.peak", sim.peakSpeed()), OritechTheme.TEXT_LIGHT);
        y += 12;
        text(g, tx, y, tw, tr("accel.stat.laps", sim.lapsCompleted()), OritechTheme.CYAN_BRIGHT);
        y += 12;
        text(g, tx, y, tw, tr("accel.stat.time",
                String.format(Locale.ROOT, "%.1f", sim.secondsElapsed()), sim.ticksElapsed()), OritechTheme.TEXT_LIGHT);
        y += 12;
        text(g, tx, y, tw, tr("accel.stat.rf", formatRf(sim.totalMotorRf())), OritechTheme.ORANGE_BRIGHT);
        y += 12;
        text(g, tx, y, tw, tr("accel.stat.rf_tick", formatRf((long) Math.round(sim.averageRfPerTick()))),
                OritechTheme.TEXT_MUTED);
        y += 12;
        long cap = ClientRuntimeConfig.acceleratorConfig().motorRfCapacity();
        text(g, tx, y, tw, tr("accel.stat.motor_peak", formatRfShort(sim.peakSingleMotorRf()), formatRfShort(cap)),
                sim.motorBufferExceeded() ? OritechTheme.STATUS_ALERT : OritechTheme.TEXT_MUTED);
        y += 12;
        text(g, tx, y, tw, tr("accel.stat.sensor", sim.maxSensorComparator(), sim.targetSensorComparator()),
                OritechTheme.TEXT_LIGHT);
        y += 12;
        if (WB.designStatus != null) {
            text(g, tx, y, tw, WB.designStatus, OritechTheme.CYAN_BRIGHT);
        } else {
            text(g, tx, y, tw, tr("accel.stat.tachyon", formatRf(sim.estimatedTachyonRf())),
                    sim.estimatedTachyonRf() > 0 ? OritechTheme.STATUS_OK : OritechTheme.TEXT_MUTED);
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
                g.fill(bx + PALETTE_BTN - 5, PALETTE_Y + 2, bx + PALETTE_BTN - 2, PALETTE_Y + 5, 0xFFE6A82E);
            }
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

        // Column 2 (Center) 3D scene header controls + bottom Auto-Design button
        list.add(new Control(205, 31, 46, 13,
                tr(WB.showBeam3d ? "accel.beam_on" : "accel.beam_off"), tr("accel.beam_tip"), true,
                WB.showBeam3d ? OritechTheme.ButtonStyle.GREEN : OritechTheme.ButtonStyle.DARK,
                () -> WB.showBeam3d = !WB.showBeam3d));
        list.add(new Control(253, 31, 26, 13, Component.literal("1:1"), tr("accel.reset_view"), true,
                OritechTheme.ButtonStyle.DARK, WB::resetPreviewView));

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

        // Column 3 Controls Row 2: Run/Pause + Speed
        list.add(new Control(TARGET_X, 78, 80, 14,
                tr(WB.playing ? "pause" : "run"), tr(WB.playing ? "control.pause" : "control.run"),
                usable, WB.playing ? OritechTheme.ButtonStyle.GREEN : OritechTheme.ButtonStyle.DARK,
                () -> {
                    WB.playing = !WB.playing;
                    if (WB.playing && WB.simulation == null) WB.resimulate();
                }));
        list.add(new Control(TARGET_X + 82, 78, 40, 14,
                Component.literal(WB.playbackSpeed + "x"), tr("accel.speed_tip"), true,
                OritechTheme.ButtonStyle.DARK,
                () -> WB.playbackSpeed = WB.playbackSpeed == 1 ? 4 : WB.playbackSpeed == 4 ? 12 : 1));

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
            WB.previewZoom = AssemblyPreview.clampZoom(WB.previewZoom * (dy > 0 ? 1.15f : 1f / 1.15f));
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
                Component name = k == AcceleratorParts.Kind.EMPTY ? tr("empty")
                        : tr("accel.part." + k.name().toLowerCase(Locale.ROOT));
                tooltip.add(Component.empty().append(name)
                        .append(Component.literal(" (" + (cell[0] + 1) + ", " + (cell[1] + 1) + ")").withStyle(ChatFormatting.GRAY)));
                var props = cachedSolved.get(AcceleratorLayout.pack(cell[0], cell[1]));
                if (props != null && !props.isEmpty()) {
                    tooltip.add(Component.literal(props.toString()).withStyle(ChatFormatting.AQUA));
                }
                tooltip.add(tr("accel.canvas_tip").copy().withStyle(ChatFormatting.DARK_GRAY));
            }
            return;
        }
        if (inPreview(x, y)) {
            tooltip.add(tr("preview_orbit_tip"));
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
