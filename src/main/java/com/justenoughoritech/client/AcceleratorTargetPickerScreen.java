package com.justenoughoritech.client;

import com.justenoughoritech.accel.AcceleratorConfig;
import com.justenoughoritech.accel.AcceleratorDesigner;
import com.justenoughoritech.network.ReactorConfigPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import static com.justenoughoritech.client.SimulatorWidget.tr;

/**
 * Scrollable, searchable modal table for choosing any synced {@code oritech:particle_collision}
 * recipe (scales smoothly to hundreds of custom modpack/KubeJS recipes) or special portal/speed goal.
 */
public final class AcceleratorTargetPickerScreen extends Screen {
    public sealed interface TargetChoice {
        record RecipeChoice(int recipeIndex, ReactorConfigPayload.CollisionRecipe recipe) implements TargetChoice {}
        record SpecialChoice(AcceleratorDesigner.GoalMode mode, int speedMetersPerSec) implements TargetChoice {}
    }

    public record RowData(
            TargetChoice choice,
            String outputId,
            int outputCount,
            String displayTitle,
            List<String> inputAIds,
            List<String> inputBIds,
            int energyOrSpeed,
            boolean isJoules,
            String searchKey
    ) {}

    private static final int PANEL_W = 368, PANEL_H = 234;
    private static final int ROWS = 7, ROW_H = 20;

    private final Screen parent;
    private final Consumer<TargetChoice> onSelect;
    private final TargetChoice currentChoice;
    private final TextViewport text = new TextViewport();

    private final List<RowData> allRows = new ArrayList<>();
    private List<RowData> filtered = List.of();
    private boolean itemsOnly;
    private String query = "";
    private int left, top, offset;
    private boolean draggingScrollbar;

    private EditBox searchBox;
    private OritechButton allTabBtn, itemsTabBtn;

    public AcceleratorTargetPickerScreen(Screen parent, Consumer<TargetChoice> onSelect, TargetChoice currentChoice) {
        super(tr("accel.picker.title"));
        this.parent = parent;
        this.onSelect = onSelect;
        this.currentChoice = currentChoice;
        populateRows();
    }

    public AcceleratorTargetPickerScreen(Screen parent, Consumer<TargetChoice> onSelect) {
        this(parent, onSelect, null);
    }

    /** Pure, client-registry-free filter helper covered by unit tests (modpack-scale recipe lists). */
    public static List<RowData> filterRows(List<RowData> rows, String query, boolean itemsOnly) {
        if (rows == null || rows.isEmpty()) return List.of();
        String trimmed = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        String[] tokens = trimmed.isEmpty() ? new String[0] : trimmed.split("\\s+");
        var out = new ArrayList<RowData>(rows.size());
        for (var row : rows) {
            if (itemsOnly && !(row.choice() instanceof TargetChoice.RecipeChoice)) continue;
            if (tokens.length > 0) {
                String hay = row.searchKey();
                boolean allMatch = true;
                for (String tok : tokens) {
                    if (!tok.isEmpty() && !hay.contains(tok)) {
                        allMatch = false;
                        break;
                    }
                }
                if (!allMatch) continue;
            }
            out.add(row);
        }
        return out;
    }

    private void populateRows() {
        allRows.clear();
        var recipes = ClientRuntimeConfig.collisionRecipes();
        for (int i = 0; i < recipes.size(); i++) {
            var r = recipes.get(i);
            String outName = itemDisplayName(r.outputId());
            String title = r.outputCount() > 1 ? outName + " ×" + r.outputCount() : outName;
            var key = new StringBuilder();
            key.append(title.toLowerCase(Locale.ROOT)).append(' ')
                    .append(r.outputId().toLowerCase(Locale.ROOT)).append(' ')
                    .append(r.recipeId().toLowerCase(Locale.ROOT)).append(' ')
                    .append(r.energyJoules()).append(" j ");
            for (String a : r.inputAIds()) {
                key.append(a.toLowerCase(Locale.ROOT)).append(' ')
                        .append(itemDisplayName(a).toLowerCase(Locale.ROOT)).append(' ');
            }
            for (String b : r.inputBIds()) {
                key.append(b.toLowerCase(Locale.ROOT)).append(' ')
                        .append(itemDisplayName(b).toLowerCase(Locale.ROOT)).append(' ');
            }
            allRows.add(new RowData(
                    new TargetChoice.RecipeChoice(i, r),
                    r.outputId(),
                    r.outputCount(),
                    title,
                    r.inputAIds(),
                    r.inputBIds(),
                    r.energyJoules(),
                    true,
                    key.toString()
            ));
        }

        AcceleratorConfig cfg = ClientRuntimeConfig.acceleratorConfig();
        if (cfg.isSpecialGoalEnabled(AcceleratorDesigner.GoalMode.NETHER_PORTAL)) {
            addSpecialRow(AcceleratorDesigner.GoalMode.NETHER_PORTAL, cfg.requiredNetherPortalEnergy(),
                    cfg.netherPortalSpeed(), "minecraft:obsidian");
        }
        if (cfg.isSpecialGoalEnabled(AcceleratorDesigner.GoalMode.END_PORTAL)) {
            addSpecialRow(AcceleratorDesigner.GoalMode.END_PORTAL, cfg.requiredEndPortalEnergy(),
                    cfg.endPortalSpeed(), "minecraft:end_portal_frame");
        }
        if (cfg.isSpecialGoalEnabled(AcceleratorDesigner.GoalMode.BLACK_HOLE)) {
            String bhIcon = BuiltInRegistries.ITEM.containsKey(Identifier.parse("oritech:black_hole_block"))
                    ? "oritech:black_hole_block" : "minecraft:ender_eye";
            addSpecialRow(AcceleratorDesigner.GoalMode.BLACK_HOLE, cfg.requiredBlackHoleSpeed(),
                    cfg.blackHoleSpeed(), bhIcon);
        }
        addSpecialRow(AcceleratorDesigner.GoalMode.CUSTOM_SPEED, AcceleratorWorkbench.INSTANCE.customTargetSpeed,
                AcceleratorWorkbench.INSTANCE.customTargetSpeed, "oritech:accelerator_sensor");
        rebuildFiltered();
    }

    private void addSpecialRow(AcceleratorDesigner.GoalMode mode, int effectiveValue, int rawCfgValue, String iconId) {
        String title = tr("accel.goal." + mode.name().toLowerCase(Locale.ROOT)).getString();
        List<String> inA = mode.fixedInputAIds();
        List<String> inB = mode.fixedInputBIds();
        boolean isJoules = mode.isCollisionGoal();
        var key = new StringBuilder();
        key.append(title).append(' ').append(mode.name()).append(' ')
                .append(effectiveValue).append(' ').append(rawCfgValue).append(' ')
                .append(isJoules ? "j " : "m/s ").append("portal special ");
        for (String a : inA) {
            key.append(a).append(' ').append(itemDisplayName(a)).append(' ');
        }
        allRows.add(new RowData(
                new TargetChoice.SpecialChoice(mode, effectiveValue),
                iconId,
                1,
                title,
                inA,
                inB,
                effectiveValue,
                isJoules,
                key.toString().toLowerCase(Locale.ROOT)
        ));
    }

    private void rebuildFiltered() {
        filtered = filterRows(allRows, query, itemsOnly);
        int maxOff = Math.max(0, filtered.size() - ROWS);
        offset = Math.clamp(offset, 0, maxOff);
    }

    @Override
    protected void init() {
        super.init();
        left = (width - PANEL_W) / 2;
        top = Math.max(2, (height - PANEL_H) / 2);

        searchBox = addRenderableWidget(new EditBox(font, left + 8, top + 24, 238, 16, tr("accel.picker.search_hint")));
        searchBox.setMaxLength(80);
        searchBox.setHint(tr("accel.picker.search_hint"));
        searchBox.setValue(query);
        searchBox.setResponder(v -> {
            query = v;
            offset = 0;
            rebuildFiltered();
        });
        setInitialFocus(searchBox);

        allTabBtn = addRenderableWidget(new OritechButton(
                left + 250, top + 24, 52, 16,
                tr("accel.picker.tab_all"), OritechTheme.ButtonStyle.ORANGE, null,
                b -> {
                    itemsOnly = false;
                    offset = 0;
                    rebuildFiltered();
                    updateTabStyles();
                }));
        itemsTabBtn = addRenderableWidget(new OritechButton(
                left + 306, top + 24, 54, 16,
                tr("accel.picker.tab_items"), OritechTheme.ButtonStyle.DARK, null,
                b -> {
                    itemsOnly = true;
                    offset = 0;
                    rebuildFiltered();
                    updateTabStyles();
                }));

        addRenderableWidget(new OritechButton(
                left + PANEL_W - 96, top + 204, 88, 18,
                Component.translatable("gui.cancel"), OritechTheme.ButtonStyle.DARK, null,
                b -> onClose()));

        updateTabStyles();
        scrollCurrentIntoView();
    }

    private void updateTabStyles() {
        if (allTabBtn != null) allTabBtn.setStyle(!itemsOnly ? OritechTheme.ButtonStyle.ORANGE : OritechTheme.ButtonStyle.DARK);
        if (itemsTabBtn != null) itemsTabBtn.setStyle(itemsOnly ? OritechTheme.ButtonStyle.ORANGE : OritechTheme.ButtonStyle.DARK);
    }

    private void scrollCurrentIntoView() {
        if (currentChoice == null) return;
        for (int i = 0; i < filtered.size(); i++) {
            if (isCurrent(filtered.get(i).choice())) {
                int maxOff = Math.max(0, filtered.size() - ROWS);
                offset = Math.clamp(i - ROWS / 2, 0, maxOff);
                return;
            }
        }
    }

    private boolean isCurrent(TargetChoice c) {
        if (currentChoice == null || c == null) return false;
        if (currentChoice instanceof TargetChoice.RecipeChoice a && c instanceof TargetChoice.RecipeChoice b) {
            return a.recipeIndex() == b.recipeIndex();
        }
        if (currentChoice instanceof TargetChoice.SpecialChoice a && c instanceof TargetChoice.SpecialChoice b) {
            return a.mode() == b.mode();
        }
        return false;
    }

    private int listX() { return left + 8; }
    private int listY() { return top + 53; }
    private int listW() { return PANEL_W - 16; }
    private int listH() { return ROWS * ROW_H + 4; }

    private void updateScrollFromMouseY(double my) {
        int maxOff = Math.max(0, filtered.size() - ROWS);
        if (maxOff <= 0) {
            offset = 0;
            return;
        }
        int trackTop = listY() + 2;
        int trackH = listH() - 4;
        int thumbH = Math.max(14, trackH * ROWS / Math.max(1, filtered.size()));
        double usable = Math.max(1.0, trackH - thumbH);
        double frac = Math.clamp((my - trackTop - thumbH / 2.0) / usable, 0.0, 1.0);
        offset = Math.clamp((int) Math.round(frac * maxOff), 0, maxOff);
    }

    /** Programmatic helper for keyboard/UI automation. */
    public void setSearchQuery(String value) {
        query = value == null ? "" : value;
        if (searchBox != null) searchBox.setValue(query);
        offset = 0;
        rebuildFiltered();
    }

    public void setScrollOffset(int newOffset) {
        int maxOff = Math.max(0, filtered.size() - ROWS);
        offset = Math.clamp(newOffset, 0, maxOff);
    }

    public int visibleRowCount() { return filtered.size(); }

    public void selectVisibleRow(int visibleIndex) {
        int idx = offset + visibleIndex;
        if (idx >= 0 && idx < filtered.size()) {
            if (onSelect != null) onSelect.accept(filtered.get(idx).choice());
            onClose();
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0) {
            int lx = listX(), ly = listY(), lw = listW(), lh = listH();
            if (event.x() >= lx && event.x() < lx + lw && event.y() >= ly && event.y() < ly + lh) {
                int maxOff = Math.max(0, filtered.size() - ROWS);
                if (maxOff > 0 && event.x() >= lx + lw - 10) {
                    draggingScrollbar = true;
                    updateScrollFromMouseY(event.y());
                    return true;
                }
                int row = ((int) event.y() - (ly + 2)) / ROW_H;
                if (row >= 0 && row < ROWS) {
                    int idx = offset + row;
                    if (idx >= 0 && idx < filtered.size()) {
                        if (onSelect != null) onSelect.accept(filtered.get(idx).choice());
                        onClose();
                        return true;
                    }
                }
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

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (dy != 0 && mx >= left && mx < left + PANEL_W && my >= listY() && my < listY() + listH()) {
            int maxOff = Math.max(0, filtered.size() - ROWS);
            int step = (minecraft != null && minecraft.hasShiftDown()) ? 3 : 1;
            offset = Math.clamp(offset + (dy < 0 ? step : -step), 0, maxOff);
            return true;
        }
        return super.mouseScrolled(mx, my, dx, dy);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER) {
            if (!filtered.isEmpty()) {
                if (onSelect != null) onSelect.accept(filtered.get(offset).choice());
                onClose();
                return true;
            }
        }
        return super.keyPressed(event);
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
        g.fill(0, 0, width, height, 0xA8101216);
        OritechTheme.panel(g, left, top, PANEL_W, PANEL_H);
        OritechTheme.headerBar(g, left + 1, top + 1, PANEL_W - 2, 19);
        text.line(g, font, title, left + 8, top + 6, PANEL_W - 88, OritechTheme.TEXT_LIGHT, false);

        Component countLbl = tr("accel.picker.count", filtered.size(), allRows.size());
        int countW = font.width(countLbl);
        text.line(g, font, countLbl, left + PANEL_W - 8 - countW, top + 6, countW + 2, OritechTheme.CYAN_BRIGHT, false);

        // Column headers
        text.line(g, font, tr("accel.picker.col_output"), left + 12, top + 43, 176, OritechTheme.TEXT_DARK, false);
        text.line(g, font, tr("accel.picker.col_inputs"), left + 194, top + 43, 84, OritechTheme.TEXT_DARK, false);
        text.line(g, font, tr("accel.picker.col_energy"), left + 282, top + 43, 76, OritechTheme.TEXT_DARK, false);

        int lx = listX(), ly = listY(), lw = listW(), lh = listH();
        OritechTheme.inset(g, lx, ly, lw, lh);

        int maxOff = Math.max(0, filtered.size() - ROWS);
        offset = Math.clamp(offset, 0, maxOff);
        int rowRight = maxOff > 0 ? lx + lw - 10 : lx + lw - 2;
        int rowW = rowRight - (lx + 2);
        RowData hoveredRow = null;

        if (filtered.isEmpty()) {
            text.paragraph(g, font, tr("accel.picker.empty"), lx + 8, ly + 12, lw - 16, 3, OritechTheme.TEXT_MUTED);
        } else {
            long cycleStep = System.currentTimeMillis() / 1500L;
            for (int r = 0; r < ROWS && offset + r < filtered.size(); r++) {
                int idx = offset + r;
                var row = filtered.get(idx);
                int ry = ly + 2 + r * ROW_H;
                boolean hovered = mouseX >= lx + 2 && mouseX < rowRight && mouseY >= ry && mouseY < ry + ROW_H;
                boolean current = isCurrent(row.choice());
                if (hovered) hoveredRow = row;

                int bg = (idx & 1) == 0 ? 0xFF22262D : 0xFF272C34;
                g.fill(lx + 2, ry, rowRight, ry + ROW_H - 1, bg);
                if (current) {
                    g.fill(lx + 2, ry, rowRight, ry + ROW_H - 1, 0x44D18B33);
                    g.outline(lx + 2, ry, rowW, ROW_H - 1, OritechTheme.ORANGE_BRIGHT);
                } else if (hovered) {
                    g.fill(lx + 2, ry, rowRight, ry + ROW_H - 1, 0x3356C8DB);
                    g.outline(lx + 2, ry, rowW, ROW_H - 1, OritechTheme.CYAN_BRIGHT);
                }

                // Output icon + title
                ItemStack outStack = resolveIcon(row.outputId());
                if (!outStack.isEmpty()) g.fakeItem(outStack, lx + 5, ry + 2);
                text.line(g, font, Component.literal(row.displayTitle()), lx + 25, ry + 6, 158,
                        current || hovered ? OritechTheme.TEXT_LIGHT : OritechTheme.TEXT_MUTED, false);

                // Inputs A + B (for collision recipes & portal collisions) or Beam target badge
                if (!row.inputAIds().isEmpty() && !row.inputBIds().isEmpty()) {
                    ItemStack inA = cyclingIcon(row.inputAIds(), cycleStep);
                    ItemStack inB = cyclingIcon(row.inputBIds(), cycleStep);
                    if (!inA.isEmpty()) g.fakeItem(inA, lx + 188, ry + 2);
                    text.line(g, font, Component.literal("+"), lx + 207, ry + 6, 8, OritechTheme.TEXT_MUTED, false);
                    if (!inB.isEmpty()) g.fakeItem(inB, lx + 216, ry + 2);
                } else if (row.choice() instanceof TargetChoice.SpecialChoice sc
                        && sc.mode() == AcceleratorDesigner.GoalMode.BLACK_HOLE) {
                    text.line(g, font, tr("accel.picker.bh_beam"), lx + 188, ry + 6, 80, OritechTheme.CYAN_BRIGHT, false);
                } else {
                    text.line(g, font, tr("accel.picker.special_beam"), lx + 188, ry + 6, 80, OritechTheme.TEXT_MUTED, false);
                }

                // Energy / Speed right-aligned badge
                String badge = String.format(Locale.ROOT, "%,d %s", row.energyOrSpeed(), row.isJoules() ? "J" : "m/s");
                int bw = font.width(badge);
                int badgeColor = row.isJoules() ? OritechTheme.ORANGE_BRIGHT : OritechTheme.CYAN_BRIGHT;
                text.line(g, font, Component.literal(badge), rowRight - 5 - bw, ry + 6, bw + 2, badgeColor, false);
            }
        }

        // Scrollbar
        if (maxOff > 0) {
            int sx = lx + lw - 7;
            int trackTop = ly + 2;
            int trackH = lh - 4;
            int thumbH = Math.max(14, trackH * ROWS / filtered.size());
            int sy = trackTop + (trackH - thumbH) * offset / maxOff;
            g.fill(sx, trackTop, sx + 5, trackTop + trackH, 0xFF14161A);
            g.fill(sx, sy, sx + 5, sy + thumbH, draggingScrollbar ? OritechTheme.ORANGE_HOVER : OritechTheme.ORANGE_BRIGHT);
        }

        // Footer hint
        text.line(g, font, tr("accel.picker.click_hint"), left + 8, top + 209, PANEL_W - 112, OritechTheme.TEXT_DARK_MUTED, false);

        super.extractRenderState(g, mouseX, mouseY, partialTick);

        // Hover tooltip on row
        if (hoveredRow != null) {
            var tip = new ArrayList<Component>();
            var cfg = ClientRuntimeConfig.acceleratorConfig();
            tip.add(Component.literal(hoveredRow.displayTitle()).withStyle(ChatFormatting.WHITE));
            if (hoveredRow.choice() instanceof TargetChoice.RecipeChoice rc) {
                tip.add(Component.literal(rc.recipe().recipeId()).withStyle(ChatFormatting.DARK_GRAY));
                tip.add(formatIngredientTip("accel.picker.tip_input_a", hoveredRow.inputAIds()));
                tip.add(formatIngredientTip("accel.picker.tip_input_b", hoveredRow.inputBIds()));
            } else if (hoveredRow.choice() instanceof TargetChoice.SpecialChoice sc) {
                if (sc.mode() == AcceleratorDesigner.GoalMode.END_PORTAL
                        || sc.mode() == AcceleratorDesigner.GoalMode.NETHER_PORTAL) {
                    tip.add(formatIngredientTip("accel.picker.tip_input_a", hoveredRow.inputAIds()));
                    tip.add(formatIngredientTip("accel.picker.tip_input_b", hoveredRow.inputBIds()));
                    int rawThreshold = sc.mode() == AcceleratorDesigner.GoalMode.END_PORTAL
                            ? cfg.endPortalSpeed() : cfg.netherPortalSpeed();
                    tip.add(tr("accel.picker.tip_portal_threshold",
                            String.format(Locale.ROOT, "%,d", rawThreshold),
                            String.format(Locale.ROOT, "%,d", hoveredRow.energyOrSpeed()))
                            .copy().withStyle(ChatFormatting.YELLOW));
                    tip.add(tr(sc.mode() == AcceleratorDesigner.GoalMode.END_PORTAL
                            ? "accel.picker.tip_end_portal_warn" : "accel.picker.tip_nether_portal_warn")
                            .copy().withStyle(ChatFormatting.RED));
                } else if (sc.mode() == AcceleratorDesigner.GoalMode.BLACK_HOLE) {
                    tip.add(tr("accel.picker.tip_bh_target",
                            String.format(Locale.ROOT, "%,d", cfg.blackHoleSpeed()))
                            .copy().withStyle(ChatFormatting.YELLOW));
                }
            }
            tip.add(tr("accel.picker.tip_energy",
                    String.format(Locale.ROOT, "%,d %s", hoveredRow.energyOrSpeed(), hoveredRow.isJoules() ? "J" : "m/s"))
                    .copy().withStyle(ChatFormatting.GOLD));
            float reqBend = cfg.requiredBendDistanceFor(hoveredRow.energyOrSpeed());
            tip.add(tr("accel.picker.tip_bend", String.format(Locale.ROOT, "%.1f", reqBend))
                    .copy().withStyle(ChatFormatting.AQUA));
            g.setComponentTooltipForNextFrame(font, tip, mouseX, mouseY);
        }
    }

    private static Component formatIngredientTip(String key, List<String> ids) {
        if (ids.isEmpty()) return tr(key, "—").copy().withStyle(ChatFormatting.GRAY);
        String first = itemDisplayName(ids.getFirst());
        if (ids.size() > 1) {
            first += " " + tr("accel.picker.tip_tag_more", ids.size() - 1).getString();
        }
        return tr(key, first).copy().withStyle(ChatFormatting.GRAY);
    }

    public static ItemStack resolveIcon(String itemId) {
        if (itemId == null || itemId.isBlank()) return ItemStack.EMPTY;
        Identifier id = Identifier.tryParse(itemId);
        if (id != null && BuiltInRegistries.ITEM.containsKey(id)) {
            return new ItemStack(BuiltInRegistries.ITEM.getValue(id));
        }
        return new ItemStack(Items.BARRIER);
    }

    private static ItemStack cyclingIcon(List<String> ids, long cycleStep) {
        if (ids == null || ids.isEmpty()) return ItemStack.EMPTY;
        int idx = (int) Math.floorMod(cycleStep, ids.size());
        return resolveIcon(ids.get(idx));
    }

    private static String itemDisplayName(String itemId) {
        if (itemId == null || itemId.isBlank()) return "—";
        Identifier id = Identifier.tryParse(itemId);
        if (id != null && BuiltInRegistries.ITEM.containsKey(id)) {
            return new ItemStack(BuiltInRegistries.ITEM.getValue(id)).getHoverName().getString();
        }
        return itemId;
    }
}
