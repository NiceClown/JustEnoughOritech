package com.justenoughoritech.client;

import com.justenoughoritech.sim.ReactorLayout;
import com.justenoughoritech.sim.ReactorParts;
import com.justenoughoritech.sim.ReactorSimulation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.HashMap;
import java.util.List;
import java.util.Optional;

final class AssemblyPreview extends PictureInPictureRenderer<AssemblyPreview.State> {
    static final float DEFAULT_PITCH = (float) Math.PI / 6, DEFAULT_YAW = (float) Math.PI / 4;
    /** Natural isometric-style tilt from top-down (~37° tilt from vertical, 53° pitch) with North UP / East RIGHT for flat accelerators. */
    static final float ACCEL_DEFAULT_PITCH = 0.92f, ACCEL_DEFAULT_YAW = 0.0f;
    static final float MIN_ZOOM = 0.4f, MAX_ZOOM = 4.0f;
    static final float ACCEL_MIN_ZOOM = 0.5f, ACCEL_MAX_ZOOM = 8.0f;
    private static final RenderType EDIT_OUTLINE = RenderType.create("just_enough_oritech_edit_area",
            RenderSetup.builder(RenderPipelines.LINES.toBuilder()
                    .withLocation(Identifier.fromNamespaceAndPath("just_enough_oritech", "pipeline/edit_area"))
                    .withDepthStencilState(Optional.empty()).build()).createRenderSetup());

    record EditArea(int x, int z, int width, int length, int y) {}

    /**
     * Optional 3D particle beam guide, animated particle packets, and key-block floor markers for Accelerator previews.
     * Each segment is {@code float[]{x0, z0, x1, z1}};
     * each particle is {@code float[]{x, z, rgbBits}};
     * each marker is {@code float[]{cellX, cellZ, argbBits}}.
     */
    record BeamOverlay(List<float[]> segments, List<float[]> particles, List<float[]> markers) {
        BeamOverlay(List<float[]> segments, List<float[]> particles) {
            this(segments, particles, List.of());
        }
    }

    record State(int x0, int y0, int x1, int y1, float scale, ScreenRectangle scissorArea,
                 ScreenRectangle bounds, List<ReactorLayout.Placement> blocks, int width, int height,
                 int length, int layer, Quaternionf orientation,
                 ReactorSimulation simulation, int maxHeat, EditArea editArea, boolean heatmap3d,
                 boolean reactorShell, float centerX, float centerY, float centerZ,
                 int minX, int maxX, int minZ, int maxZ,
                 BeamOverlay beamOverlay) implements PictureInPictureRenderState {}

    AssemblyPreview(MultiBufferSource.BufferSource buffers) { super(buffers); }

    static Quaternionf defaultOrientation() {
        return new Quaternionf().rotateX(DEFAULT_PITCH).rotateY(DEFAULT_YAW).normalize();
    }

    static Quaternionf defaultAcceleratorOrientation() {
        return new Quaternionf().rotateX(ACCEL_DEFAULT_PITCH).rotateY(ACCEL_DEFAULT_YAW).normalize();
    }

    static void orbit(Quaternionf orientation, double dx, double dy) {
        if (orientation == null) return;
        orientation.premul(new Quaternionf().rotateY((float) dx * 0.028f).rotateX((float) dy * 0.028f)).normalize();
    }

    static float clampZoom(float zoom) {
        return Math.clamp(zoom, MIN_ZOOM, MAX_ZOOM);
    }

    static float clampAcceleratorZoom(float zoom) {
        return Math.clamp(zoom, ACCEL_MIN_ZOOM, ACCEL_MAX_ZOOM);
    }

    /**
     * Computes exact 1:1 horizontal XZ plane pan delta matching screen cursor drag {@code (dragX, dragY)}
     * under any arbitrary 3D camera {@code orientation}. Clamps pan within {@code [-maxHalfX, +maxHalfX]}
     * and {@code [-maxHalfZ, +maxHalfZ]} so the accelerator can never be lost off-screen.
     */
    static void panAcceleratorPlane(Quaternionf orientation, double dragX, double dragY,
                                    float pixelsPerBlock, float[] panXZ,
                                    float maxHalfX, float maxHalfZ) {
        if (orientation == null || panXZ == null || panXZ.length < 2 || pixelsPerBlock <= 1e-4f) return;
        var ex = new Vector3f(1f, 0f, 0f);
        var ez = new Vector3f(0f, 0f, 1f);
        orientation.transform(ex);
        orientation.transform(ez);

        float a = -ex.x;
        float b = -ez.x;
        float c = ex.y;
        float d = ez.y;
        float det = a * d - b * c;
        float sx = (float) (dragX / pixelsPerBlock);
        float sy = (float) (dragY / pixelsPerBlock);

        float dPanX;
        float dPanZ;
        if (Math.abs(det) >= 0.12f) {
            dPanX = (d * sx - b * sy) / det;
            dPanZ = (-c * sx + a * sy) / det;
        } else {
            // Near edge-on horizon fallback: pan along horizontal screen axis only to avoid singularity
            float len = (float) Math.hypot(a, b);
            if (len < 1e-4f) return;
            dPanX = (a / len) * sx;
            dPanZ = (b / len) * sx;
        }
        float boundX = Math.max(1f, maxHalfX);
        float boundZ = Math.max(1f, maxHalfZ);
        panXZ[0] = Math.clamp(panXZ[0] + dPanX, -boundX, boundX);
        panXZ[1] = Math.clamp(panXZ[1] + dPanZ, -boundZ, boundZ);
    }

    /**
     * Exact replica of Minecraft 26.1.2 {@code PictureInPictureRenderer} + {@code Projection.setOrtho(..., invertY=true)}
     * + {@code AssemblyPreview} accelerator transform ({@code scale(1, -1, -1)} -> {@code orientation} -> {@code -center}).
     * Returns {@code float[]{screenX, screenY, ndcZ}} in GUI pixels (Y down) and OpenGL NDC depth (smaller = closer).
     */
    static float[] projectAcceleratorPoint(Quaternionf orientation, float scale,
                                           float px, float py, float pz,
                                           float cx, float cy, float cz,
                                           float vpW, float vpH) {
        var m = new Matrix4f()
                .translate(vpW * 0.5f, vpH * 0.5f, 0f)
                .scale(scale, scale, -scale)
                .scale(1f, -1f, -1f)
                .rotate(orientation)
                .translate(-cx, -cy, -cz);
        var view = m.transformPosition(new Vector3f(px, py, pz));
        var ortho = new Matrix4f().setOrtho(0f, vpW, vpH, 0f, -1000f, 1000f, false);
        var ndc = ortho.transformPosition(new Vector3f(view));
        // BlitRenderState maps ndc.y = +1 -> screen top (0) and ndc.y = -1 -> screen bottom (vpH)
        float screenX = (ndc.x + 1f) * 0.5f * vpW;
        float screenY = (1f - ndc.y) * 0.5f * vpH;
        return new float[]{ screenX, screenY, ndc.z };
    }

    /** Returns tight occupied bounding box {@code [minX, maxX, minZ, maxZ]} of {@code blocks}. */
    static int[] computeOccupiedBounds(List<ReactorLayout.Placement> blocks, int fallbackW, int fallbackL) {
        if (blocks == null || blocks.isEmpty()) {
            return new int[]{ 0, Math.max(1, fallbackW), 0, Math.max(1, fallbackL) };
        }
        int bx0 = Integer.MAX_VALUE, bx1 = Integer.MIN_VALUE;
        int bz0 = Integer.MAX_VALUE, bz1 = Integer.MIN_VALUE;
        for (var b : blocks) {
            if (b.x() < bx0) bx0 = b.x();
            if (b.x() + 1 > bx1) bx1 = b.x() + 1;
            if (b.z() < bz0) bz0 = b.z();
            if (b.z() + 1 > bz1) bz1 = b.z() + 1;
        }
        return new int[]{ bx0, bx1, bz0, bz1 };
    }

    /** Computes the exact pixels-per-block scale used by {@link #drawAccelerator} for 1:1 panning & minimap overlays. */
    static float computeAcceleratorScale(List<ReactorLayout.Placement> blocks, Quaternionf orientation,
                                         float zoom, int viewportW, int viewportH) {
        if (blocks == null || blocks.isEmpty()) return 1f;
        var rotCopy = orientation == null ? defaultAcceleratorOrientation() : new Quaternionf(orientation);
        int[] b = computeOccupiedBounds(blocks, 1, 1);
        int by0 = Integer.MAX_VALUE, by1 = Integer.MIN_VALUE;
        for (var blk : blocks) {
            if (blk.y() < by0) by0 = blk.y();
            if (blk.y() + 1 > by1) by1 = blk.y() + 1;
        }
        if (by0 == Integer.MAX_VALUE) { by0 = 0; by1 = 1; }
        float hx = (b[1] - b[0]) * 0.5f + 0.12f;
        float hy = (by1 - by0) * 0.5f + 0.08f;
        float hz = (b[3] - b[2]) * 0.5f + 0.12f;
        float minPx = Float.POSITIVE_INFINITY, maxPx = Float.NEGATIVE_INFINITY;
        float minPy = Float.POSITIVE_INFINITY, maxPy = Float.NEGATIVE_INFINITY;
        var tmp = new Vector3f();
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sy = -1; sy <= 1; sy += 2) {
                for (int sz = -1; sz <= 1; sz += 2) {
                    tmp.set(sx * hx, sy * hy, sz * hz);
                    rotCopy.transform(tmp);
                    if (tmp.x < minPx) minPx = tmp.x;
                    if (tmp.x > maxPx) maxPx = tmp.x;
                    if (tmp.y < minPy) minPy = tmp.y;
                    if (tmp.y > maxPy) maxPy = tmp.y;
                }
            }
        }
        float spanX = Math.max(1.5f, maxPx - minPx);
        float spanY = Math.max(1.5f, maxPy - minPy);
        float availW = Math.max(8f, viewportW - 6f);
        float availH = Math.max(8f, viewportH - 6f);
        return Math.min(availW / spanX, availH / spanY) * clampAcceleratorZoom(zoom);
    }

    static int thermalColor(int heat, int maxHeat) {
        float t = maxHeat <= 0 ? 0f : Math.clamp(heat / (float) maxHeat, 0f, 1.2f);
        if (t <= 0.35f) {
            return lerpRgb(0x2CE090, 0x4BF048, t / 0.35f);
        }
        if (t <= 0.65f) {
            return lerpRgb(0x4BF048, 0xFFE020, (t - 0.35f) / 0.30f);
        }
        if (t <= 0.85f) {
            return lerpRgb(0xFFE020, 0xFF7814, (t - 0.65f) / 0.20f);
        }
        return lerpRgb(0xFF7814, 0xFF1E2D, Math.min(1f, (t - 0.85f) / 0.15f));
    }

    static boolean shouldSkipHeatmapShellCap(boolean heatmap3d, int blockY, int coreHeight) {
        return heatmap3d && blockY > coreHeight;
    }

    static boolean isCriticalHotspot(int heat, int maxHeat) {
        return maxHeat > 0 && (long) heat * 100L >= (long) maxHeat * 65L;
    }

    private static int lerpRgb(int c0, int c1, float t) {
        float k = Math.clamp(t, 0f, 1f);
        int r0 = (c0 >> 16) & 255, g0 = (c0 >> 8) & 255, b0 = c0 & 255;
        int r1 = (c1 >> 16) & 255, g1 = (c1 >> 8) & 255, b1 = c1 & 255;
        int r = Math.round(r0 + (r1 - r0) * k);
        int g = Math.round(g0 + (g1 - g0) * k);
        int b = Math.round(b0 + (b1 - b0) * k);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    static List<ReactorLayout.Placement> shell(List<ReactorLayout.Placement> blocks, int width, int height, int length) {
        return blocks.stream().filter(block -> ReactorLayout.onShell(block, width, height, length)).toList();
    }

    static List<ReactorLayout.Placement> heatmapCutaway(List<ReactorLayout.Placement> blocks, int width, int height, int length) {
        return blocks.stream().filter(block -> {
            if (!ReactorLayout.WALL.equals(block.blockId())) return true;
            return block.y() == 0;
        }).toList();
    }

    static void draw(GuiGraphicsExtractor graphics, List<ReactorLayout.Placement> blocks,
                     int coreWidth, int coreHeight, int coreLength, int layer, ReactorSimulation simulation,
                     EditArea editArea, Quaternionf orientation, float zoom,
                     int x, int y, int width, int height, boolean heatmap3d) {
        draw(graphics, blocks, coreWidth, coreHeight, coreLength, layer, simulation, editArea,
                orientation, zoom, x, y, width, height, heatmap3d, true, null);
    }

    static void draw(GuiGraphicsExtractor graphics, List<ReactorLayout.Placement> blocks,
                     int dimWidth, int dimHeight, int dimLength, int layer, ReactorSimulation simulation,
                     EditArea editArea, Quaternionf orientation, float zoom,
                     int x, int y, int width, int height, boolean heatmap3d, boolean reactorShell) {
        draw(graphics, blocks, dimWidth, dimHeight, dimLength, layer, simulation, editArea,
                orientation, zoom, x, y, width, height, heatmap3d, reactorShell, null);
    }

    static void drawAccelerator(GuiGraphicsExtractor graphics, List<ReactorLayout.Placement> blocks,
                                int dimWidth, int dimLength, Quaternionf orientation, float zoom,
                                int x, int y, int width, int height, BeamOverlay beamOverlay) {
        drawAccelerator(graphics, blocks, dimWidth, dimLength, orientation, zoom, 0f, 0f,
                x, y, width, height, beamOverlay);
    }

    static State drawAccelerator(GuiGraphicsExtractor graphics, List<ReactorLayout.Placement> blocks,
                                int dimWidth, int dimLength, Quaternionf orientation, float zoom,
                                float panX, float panZ,
                                int x, int y, int width, int height, BeamOverlay beamOverlay) {
        return draw(graphics, blocks, dimWidth, 1, dimLength, -1, null, null,
                orientation, zoom, panX, panZ, x, y, width, height, false, false, beamOverlay);
    }

    private static void draw(GuiGraphicsExtractor graphics, List<ReactorLayout.Placement> blocks,
                             int dimWidth, int dimHeight, int dimLength, int layer, ReactorSimulation simulation,
                             EditArea editArea, Quaternionf orientation, float zoom,
                             int x, int y, int width, int height, boolean heatmap3d, boolean reactorShell,
                             BeamOverlay beamOverlay) {
        draw(graphics, blocks, dimWidth, dimHeight, dimLength, layer, simulation, editArea,
                orientation, zoom, 0f, 0f, x, y, width, height, heatmap3d, reactorShell, beamOverlay);
    }

    private static State draw(GuiGraphicsExtractor graphics, List<ReactorLayout.Placement> blocks,
                             int dimWidth, int dimHeight, int dimLength, int layer, ReactorSimulation simulation,
                             EditArea editArea, Quaternionf orientation, float zoom,
                             float panX, float panZ,
                             int x, int y, int width, int height, boolean heatmap3d, boolean reactorShell,
                             BeamOverlay beamOverlay) {
        var pose = graphics.pose();
        int left = Math.round(pose.m00() * x + pose.m20());
        int top = Math.round(pose.m11() * y + pose.m21());
        int right = Math.round(pose.m00() * (x + width) + pose.m20());
        int bottom = Math.round(pose.m11() * (y + height) + pose.m21());
        var scissor = graphics.peekScissorStack();
        var bounds = PictureInPictureRenderState.getBounds(left, top, right, bottom, scissor);
        if (bounds == null) return null;

        var rotCopy = orientation == null
                ? (reactorShell ? defaultOrientation() : defaultAcceleratorOrientation())
                : new Quaternionf(orientation);

        float baseScale;
        float cx, cy, cz;
        int minX = 0, maxX = Math.max(1, dimWidth);
        int minZ = 0, maxZ = Math.max(1, dimLength);

        if (!reactorShell && !blocks.isEmpty()) {
            // Tight occupied bounding box + exact projected-bounds auto-framing for flat accelerators
            int bx0 = Integer.MAX_VALUE, bx1 = Integer.MIN_VALUE;
            int by0 = Integer.MAX_VALUE, by1 = Integer.MIN_VALUE;
            int bz0 = Integer.MAX_VALUE, bz1 = Integer.MIN_VALUE;
            for (var b : blocks) {
                if (b.x() < bx0) bx0 = b.x();
                if (b.x() + 1 > bx1) bx1 = b.x() + 1;
                if (b.y() < by0) by0 = b.y();
                if (b.y() + 1 > by1) by1 = b.y() + 1;
                if (b.z() < bz0) bz0 = b.z();
                if (b.z() + 1 > bz1) bz1 = b.z() + 1;
            }
            minX = bx0;
            maxX = bx1;
            minZ = bz0;
            maxZ = bz1;
            float halfW = Math.max(1f, (bx1 - bx0) * 0.5f);
            float halfL = Math.max(1f, (bz1 - bz0) * 0.5f);
            cx = (bx0 + bx1) * 0.5f + Math.clamp(panX, -halfW, halfW);
            cy = (by0 + by1) * 0.5f;
            cz = (bz0 + bz1) * 0.5f + Math.clamp(panZ, -halfL, halfL);

            float hx = (bx1 - bx0) * 0.5f + 0.12f;
            float hy = (by1 - by0) * 0.5f + 0.08f;
            float hz = (bz1 - bz0) * 0.5f + 0.12f;
            float minPx = Float.POSITIVE_INFINITY, maxPx = Float.NEGATIVE_INFINITY;
            float minPy = Float.POSITIVE_INFINITY, maxPy = Float.NEGATIVE_INFINITY;
            var tmp = new Vector3f();
            for (int sx = -1; sx <= 1; sx += 2) {
                for (int sy = -1; sy <= 1; sy += 2) {
                    for (int sz = -1; sz <= 1; sz += 2) {
                        tmp.set(sx * hx, sy * hy, sz * hz);
                        rotCopy.transform(tmp);
                        if (tmp.x < minPx) minPx = tmp.x;
                        if (tmp.x > maxPx) maxPx = tmp.x;
                        if (tmp.y < minPy) minPy = tmp.y;
                        if (tmp.y > maxPy) maxPy = tmp.y;
                    }
                }
            }
            float spanX = Math.max(1.5f, maxPx - minPx);
            float spanY = Math.max(1.5f, maxPy - minPy);
            float availW = Math.max(8f, (right - left) - 6f);
            float availH = Math.max(8f, (bottom - top) - 6f);
            baseScale = Math.min(availW / spanX, availH / spanY);
        } else {
            double pad = reactorShell ? 2.0 : 0.0;
            double diag = layer >= 0
                    ? Math.hypot(dimWidth + pad, dimLength + pad) * 0.85
                    : Math.sqrt((dimWidth + pad) * (dimWidth + pad)
                    + (dimHeight + pad) * (dimHeight + pad)
                    + (dimLength + pad) * (dimLength + pad)) * 0.78;
            baseScale = (float) (Math.min(right - left - 8, bottom - top - 8) / Math.max(1.0, diag));
            cx = (float) (dimWidth + pad) / 2f;
            cy = layer < 0 ? (float) (dimHeight + pad) / 2f : layer + 0.5f;
            cz = (float) (dimLength + pad) / 2f;
        }

        float clampedZoom = reactorShell ? clampZoom(zoom) : clampAcceleratorZoom(zoom);
        float scale = baseScale * clampedZoom;
        if (scale <= 0) return null;
        int maxHeat = Math.max(1, ClientRuntimeConfig.config().maxHeat());
        graphics.nextStratum();
        var state = new State(left, top, right, bottom, scale, scissor, bounds,
                blocks, dimWidth, dimHeight, dimLength, layer, rotCopy, simulation, maxHeat, editArea, heatmap3d,
                reactorShell, cx, cy, cz, minX, maxX, minZ, maxZ, beamOverlay);
        graphics.submitPictureInPictureRenderState(state);
        return state;
    }

    static void draw(GuiGraphicsExtractor graphics, List<ReactorLayout.Placement> blocks,
                     int coreWidth, int coreHeight, int coreLength, int layer, ReactorSimulation simulation,
                     EditArea editArea, float pitch, float yaw, int x, int y, int width, int height) {
        draw(graphics, blocks, coreWidth, coreHeight, coreLength, layer, simulation, editArea,
                new Quaternionf().rotateX(pitch).rotateY(yaw).normalize(), 1.0f, x, y, width, height, false);
    }

    @Override public Class<State> getRenderStateClass() { return State.class; }
    @Override protected float getTranslateY(int height, int guiScale) { return height / 2f; }
    @Override protected String getTextureLabel() { return "Oritech assembly preview"; }

    @Override
    protected void renderToTexture(State state, PoseStack pose) {
        // PictureInPictureRenderer sets scale(s, s, -s) with orthoInvertY=true (Y down, -Z near).
        // For flat accelerators, match Minecraft's OversizedItemRenderer with scale(1, -1, -1) so
        // +Y points UP on screen, +Z is near camera, North (-Z) is UP, East (+X) is RIGHT,
        // and planar pan + Shift-orbit follow the cursor 1:1 in both X and Y.
        if (!state.reactorShell()) {
            pose.scale(1.0f, -1.0f, -1.0f);
        }
        pose.mulPose(state.orientation());
        pose.translate(-state.centerX(), -state.centerY(), -state.centerZ());

        // Subtle recessed engineering baseplate under accelerators to ground 3D blocks and clarify spacing
        if (!state.reactorShell() && !state.blocks().isEmpty()) {
            drawAcceleratorFloor(pose.last().pose(), state);
        }

        var models = Minecraft.getInstance().getModelManager().getBlockStateModelSet();
        var cache = new HashMap<BlockState, List<BlockStateModelPart>>();
        var blocksById = new HashMap<String, net.minecraft.world.level.block.Block>();
        var renderType = RenderTypes.entityCutout(TextureAtlas.LOCATION_BLOCKS);
        var output = bufferSource.getBuffer(renderType);
        var quadInstance = new QuadInstance();
        var simulation = state.simulation();
        quadInstance.setLightCoords(LightCoordsUtil.FULL_BRIGHT);
        quadInstance.setOverlayCoords(OverlayTexture.NO_OVERLAY);
        int stride = state.blocks().size() > 6_000
                ? Math.max(2, (int) Math.ceil(Math.sqrt(state.blocks().size() / 4_000.0)))
                : 1;
        var heatBoxes = state.heatmap3d() && simulation != null ? new java.util.ArrayList<int[]>() : null;
        var hotspotOutlines = state.heatmap3d() && simulation != null ? new java.util.ArrayList<int[]>() : null;
        for (var block : state.blocks()) {
            if (shouldSkipHeatmapShellCap(state.heatmap3d(), block.y(), state.height())) continue;
            if (stride > 1 && ReactorLayout.WALL.equals(block.blockId()) && !isEdge(block, state)) {
                if ((block.x() % stride != 0 && block.x() != 0 && block.x() != state.width() + 1)
                        || (block.y() % stride != 0 && block.y() != 0 && block.y() != state.height() + 1)
                        || (block.z() % stride != 0 && block.z() != 0 && block.z() != state.length() + 1)) {
                    continue;
                }
            }
            var rawBlock = blocksById.computeIfAbsent(block.blockId(),
                    id -> BuiltInRegistries.BLOCK.getValue(Identifier.parse(id)));
            var modelState = com.justenoughoritech.printer.PlacementStates.resolveState(
                    rawBlock, block, state.width(), state.reactorShell());
            var parts = cache.computeIfAbsent(modelState, blockState -> {
                var baked = new java.util.ArrayList<BlockStateModelPart>();
                models.get(blockState).collectParts(net.minecraft.util.RandomSource.create(42), baked);
                return List.copyOf(baked);
            });
            pose.pushPose();
            pose.translate(block.x(), block.y(), block.z());
            int thermalTint = 0xFFFFFFFF;
            if (state.heatmap3d() && ReactorLayout.WALL.equals(block.blockId()) && block.y() == 0) {
                thermalTint = 0xFF68707A;
            }
            if ((state.layer() >= 0 || state.heatmap3d()) && simulation != null
                    && block.x() > 0 && block.x() <= state.width()
                    && block.z() > 0 && block.z() <= state.length()
                    && (state.layer() >= 0 || (block.y() > 0 && block.y() <= state.height()))) {
                var cell = simulation.cell(block.x() - 1, block.z() - 1);
                if (cell != null) {
                    int heatColor = state.heatmap3d() ? thermalColor(cell.heat, state.maxHeat()) : SimulatorWidget.heatColor(cell.heat);
                    int r = ((heatColor >> 16 & 255) * 3 + 255) / 4;
                    int g = ((heatColor >> 8 & 255) * 3 + 255) / 4;
                    int b = ((heatColor & 255) * 3 + 255) / 4;
                    thermalTint = 0xFF000000 | (r << 16) | (g << 8) | b;
                    if (heatBoxes != null && cell.part.kind() != ReactorParts.Kind.EMPTY) {
                        if (state.maxHeat() > 0 && (long) cell.heat * 100L >= (long) state.maxHeat() * 30L) {
                            heatBoxes.add(new int[]{ block.x(), block.y(), block.z(), heatColor });
                        }
                        if (isCriticalHotspot(cell.heat, state.maxHeat())) {
                            hotspotOutlines.add(new int[]{
                                    block.x(), block.y(), block.z(),
                                    (long) cell.heat * 100L >= (long) state.maxHeat() * 90L ? 0xFFFF2436 : 0xFFFF9A18
                            });
                        }
                    }
                }
            }
            for (var part : parts) {
                for (var quad : part.getQuads(null)) {
                    if (!state.reactorShell()) {
                        quadInstance.setColor(shadeQuad(quad));
                        quadInstance.multiplyColor(thermalTint);
                    } else {
                        quadInstance.setColor(thermalTint);
                    }
                    output.putBakedQuad(pose.last(), quad, quadInstance);
                }
                for (var face : Direction.values()) {
                    quadInstance.setColor(switch (face) {
                        case UP -> 0xFFFFFFFF;
                        case DOWN -> 0xFF888888;
                        case EAST, WEST -> 0xFFBDBDBD;
                        case NORTH, SOUTH -> 0xFFDADADA;
                    });
                    quadInstance.multiplyColor(thermalTint);
                    for (var quad : part.getQuads(face)) output.putBakedQuad(pose.last(), quad, quadInstance);
                }
            }
            pose.popPose();
        }
        if (heatBoxes != null && !heatBoxes.isEmpty()) {
            bufferSource.endBatch(renderType);
            drawHeatGlowBoxes(pose.last().pose(), heatBoxes);
        }
        if (hotspotOutlines != null && !hotspotOutlines.isEmpty()) {
            drawCriticalHotspotOutlines(pose.last(), state, hotspotOutlines);
        }
        if (!state.reactorShell() && state.beamOverlay() != null) {
            bufferSource.endBatch(renderType);
            drawBeamOverlay(pose.last().pose(), state.beamOverlay());
        }
        if (state.editArea() != null) {
            // Draw after the model so the active editor area is visible through the casing.
            bufferSource.endBatch(renderType);
            drawEditArea(pose.last(), state);
        }
    }

    /** Geometric face-normal studio shading so non-full custom models (45° rings, motors) have crisp 3D depth. */
    private static int shadeQuad(BakedQuad quad) {
        Vector3fc p0 = quad.position0();
        Vector3fc p1 = quad.position1();
        Vector3fc p2 = quad.position2();
        float e1x = p1.x() - p0.x(), e1y = p1.y() - p0.y(), e1z = p1.z() - p0.z();
        float e2x = p2.x() - p0.x(), e2y = p2.y() - p0.y(), e2z = p2.z() - p0.z();
        float nx = e1y * e2z - e1z * e2y;
        float ny = e1z * e2x - e1x * e2z;
        float nz = e1x * e2y - e1y * e2x;
        float lenSq = nx * nx + ny * ny + nz * nz;
        if (lenSq < 1e-8f) {
            var dir = quad.direction();
            nx = dir.getStepX();
            ny = dir.getStepY();
            nz = dir.getStepZ();
        } else {
            float inv = (float) (1.0 / Math.sqrt(lenSq));
            nx *= inv;
            ny *= inv;
            nz *= inv;
        }
        // Key light from upper-front-right (0.30, 0.86, 0.41) + subtle cool fill (-0.48, 0.28, -0.83)
        float key = Math.max(0f, nx * 0.30f + ny * 0.86f + nz * 0.41f);
        float fill = Math.max(0f, nx * -0.48f + ny * 0.28f + nz * -0.83f);
        float brightness = Math.clamp(0.56f + 0.36f * key + 0.10f * fill, 0.50f, 1.0f);
        int ch = Math.round(brightness * 255f);
        return 0xFF000000 | (ch << 16) | (ch << 8) | ch;
    }

    private void drawAcceleratorFloor(Matrix4f mat, State state) {
        int x0 = state.minX();
        int x1 = state.maxX();
        int z0 = state.minZ();
        int z1 = state.maxZ();
        int w = x1 - x0;
        int l = z1 - z0;
        if (w <= 0 || l <= 0) return;
        var quads = bufferSource.getBuffer(RenderTypes.debugQuads());
        float y = -0.02f;
        // 4 non-overlapping outer border strips at same Y (zero depth Z-fighting)
        float pad = 0.12f;
        int rim = 0xFF2F3B4A;
        quad(quads, mat, x0 - pad, y, z0 - pad, x0 - pad, y, z0, x1 + pad, y, z0, x1 + pad, y, z0 - pad, rim);
        quad(quads, mat, x0 - pad, y, z1, x0 - pad, y, z1 + pad, x1 + pad, y, z1 + pad, x1 + pad, y, z1, rim);
        quad(quads, mat, x0 - pad, y, z0, x0 - pad, y, z1, x0, y, z1, x0, y, z0, rim);
        quad(quads, mat, x1, y, z0, x1, y, z1, x1 + pad, y, z1, x1 + pad, y, z0, rim);
        // Dark checkerboard cells (stride up for huge accelerators to stay lightweight)
        int step = (w * l > 400) ? 2 : 1;
        for (int gz = z0; gz < z1; gz += step) {
            int gzEnd = Math.min(z1, gz + step);
            for (int gx = x0; gx < x1; gx += step) {
                int gxEnd = Math.min(x1, gx + step);
                int col = (((gx / step) + (gz / step)) & 1) == 0 ? 0xFF191E26 : 0xFF1E242E;
                quad(quads, mat, gx, y, gz, gx, y, gzEnd, gxEnd, y, gzEnd, gxEnd, y, gz, col);
            }
        }
        bufferSource.endBatch(RenderTypes.debugQuads());
    }

    private void drawBeamOverlay(Matrix4f mat, BeamOverlay overlay) {
        var segments = overlay.segments();
        var particles = overlay.particles();
        var markers = overlay.markers();
        if ((segments == null || segments.isEmpty())
                && (particles == null || particles.isEmpty())
                && (markers == null || markers.isEmpty())) return;
        var quads = bufferSource.getBuffer(RenderTypes.debugQuads());
        if (markers != null) {
            // Color-coded glowing floor halos + subtle top collar frames around key functional blocks (C1, C2, Sensor, Switch, Collision/Fail)
            float padY = 0.015f;
            float topY = 1.025f;
            for (float[] m : markers) {
                float mx = m[0], mz = m[1];
                int argb = Float.floatToRawIntBits(m[2]);
                int fill = (0x55 << 24) | (argb & 0x00FFFFFF);
                int rim = (0xEE << 24) | (argb & 0x00FFFFFF);
                int topRim = (0xCC << 24) | (argb & 0x00FFFFFF);
                float out = 0.16f;
                float in = 0.08f;
                // Inner translucent pad under non-full blocks (rings/switches)
                quad(quads, mat, mx + in, padY, mz + in, mx + in, padY, mz + 1f - in,
                        mx + 1f - in, padY, mz + 1f - in, mx + 1f - in, padY, mz + in, fill);
                // 4 non-overlapping bright outer floor halo strips visible even around full-cube blocks
                quad(quads, mat, mx - out, padY, mz - out, mx - out, padY, mz + in,
                        mx + 1f + out, padY, mz + in, mx + 1f + out, padY, mz - out, rim);
                quad(quads, mat, mx - out, padY, mz + 1f - in, mx - out, padY, mz + 1f + out,
                        mx + 1f + out, padY, mz + 1f + out, mx + 1f + out, padY, mz + 1f - in, rim);
                quad(quads, mat, mx - out, padY, mz + in, mx - out, padY, mz + 1f - in,
                        mx + in, padY, mz + 1f - in, mx + in, padY, mz + in, rim);
                quad(quads, mat, mx + 1f - in, padY, mz + in, mx + 1f - in, padY, mz + 1f - in,
                        mx + 1f + out, padY, mz + 1f - in, mx + 1f + out, padY, mz + in, rim);
                // Crisp thin top-edge frame so key blocks pop out even at 40x40 overview zoom
                float tr = 0.10f;
                quad(quads, mat, mx, topY, mz, mx, topY, mz + tr, mx + 1f, topY, mz + tr, mx + 1f, topY, mz, topRim);
                quad(quads, mat, mx, topY, mz + 1f - tr, mx, topY, mz + 1f, mx + 1f, topY, mz + 1f, mx + 1f, topY, mz + 1f - tr, topRim);
                quad(quads, mat, mx, topY, mz + tr, mx, topY, mz + 1f - tr, mx + tr, topY, mz + 1f - tr, mx + tr, topY, mz + tr, topRim);
                quad(quads, mat, mx + 1f - tr, topY, mz + tr, mx + 1f - tr, topY, mz + 1f - tr, mx + 1f, topY, mz + 1f - tr, mx + 1f, topY, mz + tr, topRim);
            }
        }
        if (segments != null) {
            float yLow = 0.46f, yHigh = 0.56f, halfW = 0.055f;
            int col = 0x994CEEFF;
            for (float[] seg : segments) {
                float x0 = seg[0], z0 = seg[1], x1 = seg[2], z1 = seg[3];
                float dx = x1 - x0, dz = z1 - z0;
                float len = (float) Math.hypot(dx, dz);
                if (len < 0.05f) continue;
                float px = -dz / len * halfW;
                float pz = dx / len * halfW;
                // Horizontal ribbon at center height
                quad(quads, mat,
                        x0 - px, yHigh, z0 - pz,
                        x0 + px, yHigh, z0 + pz,
                        x1 + px, yHigh, z1 + pz,
                        x1 - px, yHigh, z1 - pz, col);
                // Vertical core fin for visibility from low angles
                quad(quads, mat,
                        x0, yLow, z0,
                        x0, yHigh, z0,
                        x1, yHigh, z1,
                        x1, yLow, z1, col);
                quad(quads, mat,
                        x1, yLow, z1,
                        x1, yHigh, z1,
                        x0, yHigh, z0,
                        x0, yLow, z0, col);
            }
        }
        if (particles != null) {
            for (float[] p : particles) {
                float px = p[0], pz = p[1];
                int rgb = Float.floatToRawIntBits(p[2]) & 0x00FFFFFF;
                drawBox(quads, mat, px, 0.52f, pz, 0.13f, 0xFF000000 | rgb);
                drawBox(quads, mat, px, 0.52f, pz, 0.22f, 0x55000000 | rgb);
            }
        }
        bufferSource.endBatch(RenderTypes.debugQuads());
    }

    private static void drawBox(VertexConsumer quads, Matrix4f mat, float cx, float cy, float cz, float r, int color) {
        float x0 = cx - r, y0 = cy - r, z0 = cz - r;
        float x1 = cx + r, y1 = cy + r, z1 = cz + r;
        quad(quads, mat, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, color);
        quad(quads, mat, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1, color);
        quad(quads, mat, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, color);
        quad(quads, mat, x1, y0, z1, x1, y1, z1, x0, y1, z1, x0, y0, z1, color);
        quad(quads, mat, x0, y0, z1, x0, y1, z1, x0, y1, z0, x0, y0, z0, color);
        quad(quads, mat, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, color);
    }

    private static boolean isEdge(ReactorLayout.Placement b, State s) {
        int ex = (b.x() == 0 || b.x() == s.width() + 1) ? 1 : 0;
        int ey = (b.y() == 0 || b.y() == s.height() + 1) ? 1 : 0;
        int ez = (b.z() == 0 || b.z() == s.length() + 1) ? 1 : 0;
        return ex + ey + ez >= 2;
    }

    private void drawHeatGlowBoxes(Matrix4f mat, List<int[]> boxes) {
        var quads = bufferSource.getBuffer(RenderTypes.debugQuads());
        for (int[] box : boxes) {
            int rgb = box[3] & 0x00FFFFFF;
            int fill = 0x72000000 | rgb;
            float x0 = box[0] - 0.025f, y0 = box[1] - 0.025f, z0 = box[2] - 0.025f;
            float x1 = box[0] + 1.025f, y1 = box[1] + 1.025f, z1 = box[2] + 1.025f;
            quad(quads, mat, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, fill);
            quad(quads, mat, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1, fill);
            quad(quads, mat, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, fill);
            quad(quads, mat, x1, y0, z1, x1, y1, z1, x0, y1, z1, x0, y0, z1, fill);
            quad(quads, mat, x0, y0, z1, x0, y1, z1, x0, y1, z0, x0, y0, z0, fill);
            quad(quads, mat, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, fill);
        }
        bufferSource.endBatch(RenderTypes.debugQuads());
    }

    private static void quad(VertexConsumer out, Matrix4f mat,
                             float x0, float y0, float z0, float x1, float y1, float z1,
                             float x2, float y2, float z2, float x3, float y3, float z3, int color) {
        out.addVertex(mat, x0, y0, z0).setColor(color);
        out.addVertex(mat, x1, y1, z1).setColor(color);
        out.addVertex(mat, x2, y2, z2).setColor(color);
        out.addVertex(mat, x3, y3, z3).setColor(color);
    }

    private void drawCriticalHotspotOutlines(PoseStack.Pose pose, State state, List<int[]> boxes) {
        float thickness = previewLineThickness(state);
        var out = bufferSource.getBuffer(EDIT_OUTLINE);
        for (int[] box : boxes) {
            drawCubeOutline(out, pose, box[0] - 0.02f, box[1] - 0.02f, box[2] - 0.02f,
                    box[0] + 1.02f, box[1] + 1.02f, box[2] + 1.02f, 0xFF14080A, 2.75f * thickness);
        }
        for (int[] box : boxes) {
            drawCubeOutline(out, pose, box[0] - 0.02f, box[1] - 0.02f, box[2] - 0.02f,
                    box[0] + 1.02f, box[1] + 1.02f, box[2] + 1.02f, box[3], 1.75f * thickness);
        }
        bufferSource.endBatch(EDIT_OUTLINE);
    }

    private static void drawCubeOutline(VertexConsumer out, PoseStack.Pose pose,
                                        float x0, float y0, float z0, float x1, float y1, float z1,
                                        int color, float thickness) {
        cubeEdge(out, pose, x0, y0, z0, x1, y0, z0, color, thickness, 1f, 0f, 0f);
        cubeEdge(out, pose, x0, y0, z1, x1, y0, z1, color, thickness, 1f, 0f, 0f);
        cubeEdge(out, pose, x0, y1, z0, x1, y1, z0, color, thickness, 1f, 0f, 0f);
        cubeEdge(out, pose, x0, y1, z1, x1, y1, z1, color, thickness, 1f, 0f, 0f);

        cubeEdge(out, pose, x0, y0, z0, x0, y1, z0, color, thickness, 0f, 1f, 0f);
        cubeEdge(out, pose, x1, y0, z0, x1, y1, z0, color, thickness, 0f, 1f, 0f);
        cubeEdge(out, pose, x0, y0, z1, x0, y1, z1, color, thickness, 0f, 1f, 0f);
        cubeEdge(out, pose, x1, y0, z1, x1, y1, z1, color, thickness, 0f, 1f, 0f);

        cubeEdge(out, pose, x0, y0, z0, x0, y0, z1, color, thickness, 0f, 0f, 1f);
        cubeEdge(out, pose, x1, y0, z0, x1, y0, z1, color, thickness, 0f, 0f, 1f);
        cubeEdge(out, pose, x0, y1, z0, x0, y1, z1, color, thickness, 0f, 0f, 1f);
        cubeEdge(out, pose, x1, y1, z0, x1, y1, z1, color, thickness, 0f, 0f, 1f);
    }

    private static void cubeEdge(VertexConsumer out, PoseStack.Pose pose,
                                 float x0, float y0, float z0, float x1, float y1, float z1,
                                 int color, float thickness, float nx, float ny, float nz) {
        out.addVertex(pose, x0, y0, z0).setColor(color).setNormal(pose, nx, ny, nz).setLineWidth(thickness);
        out.addVertex(pose, x1, y1, z1).setColor(color).setNormal(pose, nx, ny, nz).setLineWidth(thickness);
    }

    private static float previewLineThickness(State state) {
        var window = Minecraft.getInstance().getWindow();
        // The line shader gets the main framebuffer size, while this preview uses a smaller target.
        float widthRatio = (float) window.getGuiScaledWidth() / (state.x1() - state.x0());
        float heightRatio = (float) window.getGuiScaledHeight() / (state.y1() - state.y0());
        return window.getGuiScale() * Math.max(widthRatio, heightRatio);
    }

    private void drawEditArea(PoseStack.Pose pose, State state) {
        float thickness = previewLineThickness(state);
        var out = bufferSource.getBuffer(EDIT_OUTLINE);
        outline(out, pose, state.editArea(), 0xFF11271B, 2.75f * thickness);
        outline(out, pose, state.editArea(), 0xFF62FF72, 1.75f * thickness);
        bufferSource.endBatch(EDIT_OUTLINE);
    }

    private static void outline(VertexConsumer out, PoseStack.Pose pose, EditArea area, int color, float thickness) {
        int x = area.x(), endX = x + area.width(), z = area.z(), endZ = z + area.length(), y = area.y();
        line(out, pose, x, y, z, endX, z, color, thickness);
        line(out, pose, x, y, endZ, endX, endZ, color, thickness);
        line(out, pose, x, y, z, x, endZ, color, thickness);
        line(out, pose, endX, y, z, endX, endZ, color, thickness);
    }

    private static void line(VertexConsumer out, PoseStack.Pose pose, int x, int y, int z, int endX, int endZ,
                             int color, float thickness) {
        int dx = Integer.signum(endX - x), dz = Integer.signum(endZ - z);
        out.addVertex(pose, x, y, z).setColor(color).setNormal(pose, dx, 0, dz).setLineWidth(thickness);
        out.addVertex(pose, endX, y, endZ).setColor(color).setNormal(pose, dx, 0, dz).setLineWidth(thickness);
    }
}
