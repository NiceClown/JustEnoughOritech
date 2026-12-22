package com.justenoughoritech.client;

import com.justenoughoritech.accel.AcceleratorDesigner.GoalMode;
import com.justenoughoritech.accel.AcceleratorRedstoneGuide.Guide;
import com.justenoughoritech.accel.AcceleratorSimulation.InjectionMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;

import static com.justenoughoritech.client.SimulatorWidget.tr;

/** Shared camera navigation for both accelerator views and guided startup in Simple Mode. */
final class AcceleratorTour {
    enum Point {
        C1(0xFFFF896C, "accel.poi.c1_tip"),
        C2(0xFFFFBE55, "accel.poi.c2_tip"),
        S(0xFFC9A3FF, "accel.poi.sensor_tip"),
        SW(0xFFFF77AB, "accel.poi.switch_tip"),
        X(0xFFFFEA60, "accel.astra.collision");

        final int color;
        final String tip;
        Point(int color, String tip) {
            this.color = color;
            this.tip = tip;
        }
    }

    record Step(Point point, Component text) {}
    private record Label(Point point, int x, int y, int width) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + width && my >= y && my < y + 12;
        }

        boolean overlaps(Label other) {
            return x < other.x + other.width + 2 && x + width + 2 > other.x && Math.abs(y - other.y) < 14;
        }
    }

    private record Flight(long start, float x, float z, float zoom, float endX, float endZ, float endZoom) {}
    private final AcceleratorWorkbench wb = AcceleratorWorkbench.INSTANCE;
    private final EnumMap<Point, BlockPos> positions = new EnumMap<>(Point.class);
    private final List<Label> labels = new ArrayList<>();
    private final List<Step> steps = new ArrayList<>();
    private Flight flight;
    private float centerX, centerZ;
    private int index = -1;
    private Point focus;
    boolean showLabels = true;

    void refresh(Guide guide, int[] bounds) {
        cancel();
        centerX = (bounds[0] + bounds[1]) / 2f;
        centerZ = (bounds[2] + bounds[3]) / 2f;
        positions.clear();
        if (guide.hasController1()) positions.put(Point.C1, guide.controller1().cell());
        if (guide.hasController2()) positions.put(Point.C2, guide.controller2().cell());
        if (guide.hasSensor()) positions.put(Point.S, guide.sensorCell());
        if (guide.hasSwitchRing()) positions.put(Point.SW, guide.switchRingCell());
        if (wb.goalMode.isCollisionGoal() && wb.simulation != null && wb.simulation.collisionCell() != null) {
            positions.put(Point.X, wb.simulation.collisionCell());
        }
        steps.clear();
        boolean wired = wb.layout.hasRedstone();
        steps.add(new Step(null, tr("accel.astra.power", guide.motorCount())));
        if (guide.hasController1()) addInput(Point.C1, wired);
        if (guide.hasController2()) addInput(Point.C2, wired);
        if (!wired && guide.usesSpeedTrigger()) {
            steps.add(new Step(Point.S, tr("accel.astra.trigger", guide.triggerComparatorLevel())));
        }
        if (wb.goalMode == GoalMode.BLACK_HOLE) {
            steps.add(new Step(Point.SW, tr("accel.astra.portal_aim")));
        } else if (wb.goalMode == GoalMode.END_PORTAL || wb.goalMode == GoalMode.NETHER_PORTAL) {
            steps.add(new Step(Point.X, tr(wb.goalMode == GoalMode.END_PORTAL
                    ? "accel.astra.end_warning" : "accel.astra.nether_warning")));
        }
        String launch = wired ? "accel.astra.start" : "accel.astra.start_manual";
        if (!wired && guide.effectiveMode() == InjectionMode.SIMULTANEOUS_COLLIDER) launch = "accel.astra.start_both";
        steps.add(new Step(Point.C1, tr(launch)));
        if (wb.goalMode == GoalMode.COLLISION_RECIPE) {
            steps.add(new Step(Point.X, tr("accel.astra.collect")));
        }
    }

    private void addInput(Point point, boolean wired) {
        Component message;
        if (!wb.goalMode.isCollisionGoal()) {
            message = tr(wired ? "accel.astra.load_any" : "accel.astra.load_any_manual");
        } else {
            var recipe = wb.selectedRecipe();
            boolean first = point == Point.C1;
            List<String> ids = first ? wb.goalMode.fixedInputAIds() : wb.goalMode.fixedInputBIds();
            if (wb.goalMode == GoalMode.COLLISION_RECIPE && recipe != null) {
                ids = first ? recipe.inputAIds() : recipe.inputBIds();
            }
            if (ids.size() == 1) {
                Component item = AcceleratorTargetPickerScreen.resolveIcon(ids.getFirst()).getHoverName();
                message = wired ? tr("accel.astra.load_named", item, point.name())
                        : tr("accel.astra.load_manual_named", point.name(), item);
            } else {
                message = tr(wired ? "accel.astra.load" : "accel.astra.load_manual", point.name(), point.name());
            }
        }
        steps.add(new Step(point, message));
    }

    boolean available(Point point) { return positions.containsKey(point); }
    boolean guiding() { return index >= 0; }
    Step current() { return steps.get(index); }
    boolean last() { return index == steps.size() - 1; }
    int index() { return index; }
    int count() { return steps.size(); }
    Point focused() { return focus; }

    void step(int next) {
        if (next < 0 || next >= steps.size()) {
            reset();
            return;
        }
        index = next;
        moveTo(current().point());
    }

    void reset() {
        cancel();
        wb.resetPreviewView();
    }

    void cancel() {
        index = -1;
        labels.clear();
        manualCamera();
    }

    void manualCamera() {
        flight = null;
        focus = null;
    }

    void moveTo(Point point) {
        var cell = point == null ? null : positions.get(point);
        focus = cell == null ? null : point;
        float zoom = cell == null ? 1f : AssemblyPreview.clampAcceleratorZoom(
                Math.max(2.2f, Math.max(wb.layout.width(), wb.layout.length()) / 8f));
        flight = new Flight(System.nanoTime(), wb.previewPanX, wb.previewPanZ, wb.previewZoom,
                cell == null ? 0 : cell.getX() + 0.5f - centerX,
                cell == null ? 0 : cell.getZ() + 0.5f - centerZ, zoom);
    }

    void animate() {
        if (flight == null) return;
        float t = Math.clamp((System.nanoTime() - flight.start()) / 300_000_000f, 0f, 1f);
        float blend = t * t * (3 - 2 * t);
        wb.previewPanX = flight.x() + (flight.endX() - flight.x()) * blend;
        wb.previewPanZ = flight.z() + (flight.endZ() - flight.z()) * blend;
        wb.previewZoom = flight.zoom() + (flight.endZoom() - flight.zoom()) * blend;
        if (t >= 1) flight = null;
    }

    Point hit(double mx, double my) {
        if (!showLabels) return null;
        for (Label label : labels) if (label.contains(mx, my)) return label.point();
        return null;
    }

    // Use the very same projection, occupied bounds and scale as the submitted 3D frame.
    void drawLabels(GuiGraphics g, AssemblyPreview.State view, Point hover,
                    int x, int y, int width, int height) {
        labels.clear();
        if (view == null || !showLabels) return;
        int right = x + width, bottom = y + height;
        var font = Minecraft.getInstance().font;
        var pose = g.pose().last().pose();
        Point highlight = hover != null ? hover : focus;
        for (var entry : positions.entrySet()) {
            Point point = entry.getKey();
            boolean hot = point == highlight;
            var cell = entry.getValue();
            var pos = new Vector3f(cell.getX() + .5f - view.centerX(), .8f - view.centerY(),
                    cell.getZ() + .5f - view.centerZ());
            view.orientation().transform(pos);
            int px = Math.round(((view.x0() + view.x1()) * .5f + pos.x * view.scale() - pose.m30()) / pose.m00());
            int py = Math.round(((view.y0() + view.y1()) * .5f - pos.y * view.scale() - pose.m31()) / pose.m11());
            if (px < x + 3 || px >= right - 3 || py < y + 3 || py >= bottom - 3) continue;
            int w = font.width(point.name()) + 6;
            int left = Math.clamp(px + (px < x + width / 2 ? 10 : -w - 10), x + 1, right - w - 1);
            Label label = place(point, left, py, w, y, bottom);
            if (label == null) continue;
            labels.add(label);
            int ink = hot ? 0xFFFFFFFF : point.color;
            int mid = label.y() + 6;
            g.fill(px, Math.min(py, mid), px + 1, Math.max(py, mid) + 1, ink);
            g.fill(Math.min(px, left), mid, Math.max(px + 1, left + w), mid + 1, ink);
            g.renderOutline(px - 2, py - 2, 5, 5, ink);
            g.fill(left, label.y(), left + w, label.y() + 12, hot ? point.color : 0xFF171B22);
            g.renderOutline(left, label.y(), w, 12, ink);
            g.drawString(font, Component.literal(point.name()), left + 3, label.y() + 2,
                    hot ? OritechTheme.TEXT_DARK : ink, false);
        }
    }

    private Label place(Point point, int x, int py, int width, int top, int bottom) {
        for (int dy : new int[]{-18, 7, -33, 22, -48, 37, -63, 52}) {
            int y = py + dy;
            if (y <= top || y + 12 >= bottom) continue;
            var candidate = new Label(point, x, y, width);
            if (labels.stream().noneMatch(candidate::overlaps)) return candidate;
        }
        return null;
    }
}
