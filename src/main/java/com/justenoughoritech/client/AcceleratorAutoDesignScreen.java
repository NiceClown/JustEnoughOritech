package com.justenoughoritech.client;

import com.justenoughoritech.accel.AcceleratorConfig;
import com.justenoughoritech.accel.AcceleratorDesigner;
import com.justenoughoritech.network.ReactorConfigPayload;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;

import static com.justenoughoritech.client.SimulatorWidget.tr;

/**
 * Flexible Particle Accelerator Auto-Designer modal supporting target recipe / portal / black hole / custom speed
 * via the scrollable {@link AcceleratorTargetPickerScreen} table, plus max ramp time (seconds), max cycles (laps),
 * max motors, max footprint, injection topology, priority, sensor, and tachyon collectors.
 */
public final class AcceleratorAutoDesignScreen extends Screen {
    private static final AcceleratorWorkbench WB = AcceleratorWorkbench.INSTANCE;
    private static final int PANEL_W = 356, PANEL_H = 238;

    private final Screen parent;
    private final TextViewport text = new TextViewport();
    private int left, top;

    private AcceleratorDesigner.GoalMode goalMode;
    private int recipeIndex;
    private AcceleratorDesigner.InjectionPlan injectionPlan;
    private AcceleratorDesigner.Priority priority;
    private boolean includeSensor;
    private boolean includeTachyon;

    // Draft field values preserved across child-screen (TargetPicker) init() re-entries
    private String speedDraft;
    private String timeSecDraft;
    private String maxLapsDraft;
    private String maxMotorsDraft;
    private String maxFootprintDraft;

    private EditBox speedBox, timeSecBox, maxLapsBox, maxMotorsBox, maxFootprintBox;
    private OritechButton goalBtn, targetPickerBtn, planBtn, priorityBtn, sensorBtn, tachyonBtn;
    private Component errorText = Component.empty();

    public AcceleratorAutoDesignScreen(Screen parent) {
        super(tr("accel.auto_title"));
        this.parent = parent;
        var prev = WB.lastRequest;
        this.goalMode = prev != null ? prev.goalMode() : WB.goalMode;
        this.recipeIndex = WB.selectedRecipeIndex;
        this.injectionPlan = prev != null ? prev.injectionPlan() : AcceleratorDesigner.Request.defaultPlan(goalMode);
        this.priority = prev != null ? prev.priority() : AcceleratorDesigner.Priority.BALANCED;
        this.includeSensor = prev == null || prev.includeSensor();
        this.includeTachyon = prev != null && prev.includeTachyonCollectors();

        int initSpeed = prev != null ? prev.targetValue() : WB.effectiveTargetSpeed();
        this.speedDraft = Integer.toString(initSpeed);
        this.timeSecDraft = prev != null && prev.maxRampTicks() > 0 ? Integer.toString(Math.max(1, prev.maxRampTicks() / 20)) : "";
        this.maxLapsDraft = prev != null && prev.maxLaps() > 0 ? Integer.toString(prev.maxLaps()) : "";
        this.maxMotorsDraft = prev != null && prev.maxMotors() > 0 ? Integer.toString(prev.maxMotors()) : "";
        this.maxFootprintDraft = prev != null ? Integer.toString(prev.maxFootprint()) : "64";
    }

    @Override
    protected void init() {
        super.init();
        left = (width - PANEL_W) / 2;
        top = Math.max(2, (height - PANEL_H) / 2);

        // Row 1: Goal Mode + Clickable Scrollable Target Picker Button (replaces < > arrows)
        goalBtn = addRenderableWidget(new OritechButton(
                left + 8, top + 34, 134, 18,
                goalLabel(), OritechTheme.ButtonStyle.DARK, tr("accel.auto.goal_tip"),
                b -> cycleGoal()));

        targetPickerBtn = addRenderableWidget(new OritechButton(
                left + 146, top + 34, 202, 18,
                Component.empty(), OritechTheme.ButtonStyle.DARK, tr("accel.picker.open_tip"),
                b -> openTargetPicker()));

        // Row 2: Target Speed/Energy + Injection Topology
        speedBox = addNumericBox(left + 8, top + 68, 98, 15, speedDraft, 6);
        speedBox.setResponder(v -> speedDraft = v);
        planBtn = addRenderableWidget(new OritechButton(
                left + 114, top + 68, 234, 16,
                planLabel(), OritechTheme.ButtonStyle.DARK, tr("accel.auto.plan_tip"),
                b -> cyclePlan()));

        // Row 3: Flexible Constraints (Max Time sec, Max Laps, Max Motors, Max Footprint)
        timeSecBox = addNumericBox(left + 8, top + 102, 78, 15, timeSecDraft, 4);
        timeSecBox.setResponder(v -> timeSecDraft = v);
        maxLapsBox = addNumericBox(left + 94, top + 102, 78, 15, maxLapsDraft, 4);
        maxLapsBox.setResponder(v -> maxLapsDraft = v);
        maxMotorsBox = addNumericBox(left + 180, top + 102, 78, 15, maxMotorsDraft, 3);
        maxMotorsBox.setResponder(v -> maxMotorsDraft = v);
        maxFootprintBox = addNumericBox(left + 266, top + 102, 82, 15, maxFootprintDraft, 3);
        maxFootprintBox.setResponder(v -> maxFootprintDraft = v);

        timeSecBox.setHint(tr("accel.auto.auto_hint"));
        maxLapsBox.setHint(tr("accel.auto.auto_hint"));
        maxMotorsBox.setHint(tr("accel.auto.auto_hint"));

        // Row 4: Optimization Priority + Optional Modules
        priorityBtn = addRenderableWidget(new OritechButton(
                left + 8, top + 136, 126, 16,
                priorityLabel(), OritechTheme.ButtonStyle.DARK, tr("accel.auto.priority_tip"),
                b -> cyclePriority()));

        sensorBtn = addRenderableWidget(new OritechButton(
                left + 140, top + 136, 100, 16,
                sensorLabel(), includeSensor ? OritechTheme.ButtonStyle.GREEN : OritechTheme.ButtonStyle.DARK,
                tr("accel.auto.sensor_tip"),
                b -> {
                    includeSensor = !includeSensor;
                    refreshButtons();
                }));

        tachyonBtn = addRenderableWidget(new OritechButton(
                left + 244, top + 136, 104, 16,
                tachyonLabel(), includeTachyon ? OritechTheme.ButtonStyle.GREEN : OritechTheme.ButtonStyle.DARK,
                tr("accel.auto.tachyon_tip"),
                b -> {
                    includeTachyon = !includeTachyon;
                    refreshButtons();
                }));

        // Bottom actions
        addRenderableWidget(new OritechButton(
                left + 8, top + 212, 168, 18,
                tr("accel.auto.build"), OritechTheme.ButtonStyle.ORANGE, tr("accel.auto.build_tip"),
                b -> submit()));
        addRenderableWidget(new OritechButton(
                left + 182, top + 212, 166, 18,
                Component.translatable("gui.cancel"), OritechTheme.ButtonStyle.DARK, null,
                b -> onClose()));

        refreshButtons();
    }

    private EditBox addNumericBox(int x, int y, int w, int h, String initial, int maxLen) {
        var box = new EditBox(font, x, y, w, h, Component.empty());
        box.setMaxLength(maxLen);
        box.setFilter(s -> s.isEmpty() || s.chars().allMatch(Character::isDigit));
        box.setValue(initial == null ? "" : initial);
        return addRenderableWidget(box);
    }

    private void openTargetPicker() {
        if (minecraft == null) return;
        minecraft.setScreen(new AcceleratorTargetPickerScreen(this, this::applyTargetChoice, currentTargetChoice()));
    }

    private AcceleratorTargetPickerScreen.TargetChoice currentTargetChoice() {
        if (goalMode == AcceleratorDesigner.GoalMode.COLLISION_RECIPE) {
            var r = currentRecipe();
            if (r != null) return new AcceleratorTargetPickerScreen.TargetChoice.RecipeChoice(recipeIndex, r);
        }
        return new AcceleratorTargetPickerScreen.TargetChoice.SpecialChoice(goalMode, parseInt(speedDraft, WB.effectiveTargetSpeed()));
    }

    public void applyTargetChoice(AcceleratorTargetPickerScreen.TargetChoice choice) {
        if (choice == null) return;
        if (choice instanceof AcceleratorTargetPickerScreen.TargetChoice.RecipeChoice rc) {
            goalMode = AcceleratorDesigner.GoalMode.COLLISION_RECIPE;
            recipeIndex = rc.recipeIndex();
            WB.selectedRecipeIndex = recipeIndex;
            speedDraft = Integer.toString(rc.recipe().energyJoules());
            if (speedBox != null) speedBox.setValue(speedDraft);
            if (injectionPlan == AcceleratorDesigner.InjectionPlan.SWITCH_EJECTOR) {
                injectionPlan = AcceleratorDesigner.InjectionPlan.AUTO_DELAYED;
            }
        } else if (choice instanceof AcceleratorTargetPickerScreen.TargetChoice.SpecialChoice sc) {
            goalMode = sc.mode();
            speedDraft = Integer.toString(sc.speedMetersPerSec());
            if (speedBox != null) speedBox.setValue(speedDraft);
            if (sc.mode() == AcceleratorDesigner.GoalMode.NETHER_PORTAL
                    || sc.mode() == AcceleratorDesigner.GoalMode.END_PORTAL
                    || sc.mode() == AcceleratorDesigner.GoalMode.BLACK_HOLE) {
                injectionPlan = AcceleratorDesigner.InjectionPlan.SWITCH_EJECTOR;
            }
        }
        refreshButtons();
    }

    private void cycleGoal() {
        var vals = AcceleratorDesigner.GoalMode.values();
        goalMode = vals[(goalMode.ordinal() + 1) % vals.length];
        AcceleratorConfig cfg = ClientRuntimeConfig.acceleratorConfig();
        switch (goalMode) {
            case COLLISION_RECIPE -> {
                var r = currentRecipe();
                if (r != null) {
                    speedDraft = Integer.toString(r.energyJoules());
                    speedBox.setValue(speedDraft);
                }
                if (injectionPlan == AcceleratorDesigner.InjectionPlan.SWITCH_EJECTOR) {
                    injectionPlan = AcceleratorDesigner.InjectionPlan.AUTO_DELAYED;
                }
            }
            case NETHER_PORTAL -> {
                speedDraft = Integer.toString(cfg.netherPortalSpeed());
                speedBox.setValue(speedDraft);
                injectionPlan = AcceleratorDesigner.InjectionPlan.SWITCH_EJECTOR;
            }
            case END_PORTAL -> {
                speedDraft = Integer.toString(cfg.endPortalSpeed());
                speedBox.setValue(speedDraft);
                injectionPlan = AcceleratorDesigner.InjectionPlan.SWITCH_EJECTOR;
            }
            case BLACK_HOLE -> {
                speedDraft = Integer.toString(cfg.blackHoleSpeed());
                speedBox.setValue(speedDraft);
                injectionPlan = AcceleratorDesigner.InjectionPlan.SWITCH_EJECTOR;
            }
            case CUSTOM_SPEED -> {}
        }
        refreshButtons();
    }

    private void cyclePlan() {
        var vals = AcceleratorDesigner.InjectionPlan.values();
        injectionPlan = vals[(injectionPlan.ordinal() + 1) % vals.length];
        refreshButtons();
    }

    private void cyclePriority() {
        var vals = AcceleratorDesigner.Priority.values();
        priority = vals[(priority.ordinal() + 1) % vals.length];
        refreshButtons();
    }

    private void refreshButtons() {
        if (goalBtn != null) goalBtn.setMessage(goalLabel());
        if (planBtn != null) planBtn.setMessage(planLabel());
        if (priorityBtn != null) priorityBtn.setMessage(priorityLabel());
        if (sensorBtn != null) {
            sensorBtn.setMessage(sensorLabel());
            sensorBtn.setStyle(includeSensor ? OritechTheme.ButtonStyle.GREEN : OritechTheme.ButtonStyle.DARK);
        }
        if (tachyonBtn != null) {
            tachyonBtn.setMessage(tachyonLabel());
            tachyonBtn.setStyle(includeTachyon ? OritechTheme.ButtonStyle.GREEN : OritechTheme.ButtonStyle.DARK);
        }
    }

    private ReactorConfigPayload.CollisionRecipe currentRecipe() {
        var list = WB.recipes();
        if (list.isEmpty()) return null;
        return list.get(Math.floorMod(recipeIndex, list.size()));
    }

    private Component goalLabel() {
        return tr("accel.goal." + goalMode.name().toLowerCase(Locale.ROOT));
    }

    private Component planLabel() {
        return tr("accel.plan." + injectionPlan.name().toLowerCase(Locale.ROOT));
    }

    private Component priorityLabel() {
        return tr("accel.priority." + priority.name().toLowerCase(Locale.ROOT));
    }

    private Component sensorLabel() {
        return tr(includeSensor ? "accel.auto.sensor_on" : "accel.auto.sensor_off");
    }

    private Component tachyonLabel() {
        return tr(includeTachyon ? "accel.auto.tachyon_on" : "accel.auto.tachyon_off");
    }

    private static int parseInt(String raw, int fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private int parseInt(EditBox box, int fallback) {
        return box == null ? fallback : parseInt(box.getValue(), fallback);
    }

    public void configureForAutomation(int targetSpeed, int maxSec, int maxLaps,
                                       AcceleratorDesigner.Priority prio, boolean sensor, boolean tachyon) {
        this.speedDraft = Integer.toString(targetSpeed);
        this.timeSecDraft = maxSec > 0 ? Integer.toString(maxSec) : "";
        this.maxLapsDraft = maxLaps > 0 ? Integer.toString(maxLaps) : "";
        this.priority = prio;
        this.includeSensor = sensor;
        this.includeTachyon = tachyon;
        if (speedBox != null) speedBox.setValue(speedDraft);
        if (timeSecBox != null) timeSecBox.setValue(timeSecDraft);
        if (maxLapsBox != null) maxLapsBox.setValue(maxLapsDraft);
        refreshButtons();
    }

    public void submitDesign() {
        submit();
    }

    private void submit() {
        int speed = parseInt(speedBox, -1);
        if (speed < 1 || speed > 50_000) {
            errorText = tr("accel.auto.err_speed");
            return;
        }
        int maxSec = parseInt(timeSecBox, 0);
        int maxLaps = parseInt(maxLapsBox, 0);
        int maxMotors = parseInt(maxMotorsBox, 0);
        int maxFootprint = parseInt(maxFootprintBox, 64);
        if (maxFootprint < 7 || maxFootprint > 128) {
            errorText = tr("accel.auto.err_footprint");
            return;
        }
        int maxTicks = maxSec > 0 ? Math.min(20_000, maxSec * 20) : 0;
        var req = new AcceleratorDesigner.Request(
                goalMode, speed, injectionPlan, maxTicks, maxLaps, maxMotors, maxFootprint,
                priority, includeSensor, includeTachyon);
        WB.selectedRecipeIndex = recipeIndex;
        WB.startAutoDesign(req);
        onClose();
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
        text.line(g, font, title, left + 8, top + 6, PANEL_W - 16, OritechTheme.TEXT_LIGHT, false);

        // Row labels
        text.line(g, font, tr("accel.auto.goal_label"), left + 8, top + 24, 134, OritechTheme.TEXT_DARK, false);
        text.line(g, font, tr("accel.auto.recipe_label"), left + 146, top + 24, 202, OritechTheme.TEXT_DARK, false);

        text.line(g, font, tr("accel.auto.speed_label"), left + 8, top + 58, 102, OritechTheme.TEXT_DARK, false);
        text.line(g, font, tr("accel.auto.plan_label"), left + 114, top + 58, 234, OritechTheme.TEXT_DARK, false);

        text.line(g, font, tr("accel.auto.max_time"), left + 8, top + 91, 80, OritechTheme.TEXT_DARK, false);
        text.line(g, font, tr("accel.auto.max_laps"), left + 94, top + 91, 80, OritechTheme.TEXT_DARK, false);
        text.line(g, font, tr("accel.auto.max_motors"), left + 180, top + 91, 80, OritechTheme.TEXT_DARK, false);
        text.line(g, font, tr("accel.auto.max_footprint"), left + 266, top + 91, 84, OritechTheme.TEXT_DARK, false);

        text.line(g, font, tr("accel.auto.priority_label"), left + 8, top + 125, 126, OritechTheme.TEXT_DARK, false);
        text.line(g, font, tr("accel.auto.modules_label"), left + 140, top + 125, 208, OritechTheme.TEXT_DARK, false);

        // Live Physics Preview Box
        OritechTheme.inset(g, left + 8, top + 158, PANEL_W - 16, 48);
        int curSpeed = Math.max(1, parseInt(speedBox, WB.effectiveTargetSpeed()));
        var cfg = ClientRuntimeConfig.acceleratorConfig();
        float reqBend = cfg.requiredBendDistanceFor(curSpeed);
        int comp = AcceleratorConfig.sensorComparatorOutput(curSpeed);
        text.line(g, font, tr("accel.auto.physics_preview",
                String.format(Locale.ROOT, "%.1f", reqBend), comp,
                cfg.bendTripleMin() ? "3·min+max" : "a+b"),
                left + 13, top + 163, PANEL_W - 26, OritechTheme.CYAN_BRIGHT, false);
        text.paragraph(g, font, tr("accel.auto.constraints_hint"),
                left + 13, top + 175, PANEL_W - 26, 2, OritechTheme.TEXT_MUTED);
        if (!errorText.getString().isEmpty()) {
            text.line(g, font, errorText, left + 13, top + 195, PANEL_W - 26, OritechTheme.STATUS_ALERT, false);
        }

        // Render buttons & EditBoxes first
        super.extractRenderState(g, mouseX, mouseY, partialTick);

        // Overlay icon, target text, and dropdown indicator ON TOP of targetPickerBtn
        drawTargetPickerOverlay(g);
    }

    private void drawTargetPickerOverlay(GuiGraphicsExtractor g) {
        int bx = left + 146, by = top + 34, bw = 202;
        var recipe = currentRecipe();
        if (goalMode == AcceleratorDesigner.GoalMode.COLLISION_RECIPE && recipe != null) {
            Identifier outId = Identifier.tryParse(recipe.outputId());
            if (outId != null && BuiltInRegistries.ITEM.containsKey(outId)) {
                var stack = new ItemStack(BuiltInRegistries.ITEM.getValue(outId));
                g.fakeItem(stack, bx + 3, by + 1);
                text.line(g, font, Component.literal(stack.getHoverName().getString() + " (" + recipe.energyJoules() + " J)"),
                        bx + 22, by + 5, bw - 36, OritechTheme.TEXT_LIGHT, false);
            } else {
                text.line(g, font, Component.literal(recipe.outputId() + " (" + recipe.energyJoules() + " J)"),
                        bx + 6, by + 5, bw - 20, OritechTheme.TEXT_LIGHT, false);
            }
        } else {
            String iconId = switch (goalMode) {
                case NETHER_PORTAL -> "minecraft:obsidian";
                case END_PORTAL -> "minecraft:end_portal_frame";
                case BLACK_HOLE -> BuiltInRegistries.ITEM.containsKey(Identifier.parse("oritech:black_hole_block"))
                        ? "oritech:black_hole_block" : "minecraft:ender_eye";
                default -> "oritech:accelerator_sensor";
            };
            var icon = AcceleratorTargetPickerScreen.resolveIcon(iconId);
            if (!icon.isEmpty()) g.fakeItem(icon, bx + 3, by + 1);
            int spd = Math.max(1, parseInt(speedDraft, WB.effectiveTargetSpeed()));
            text.line(g, font, Component.literal(goalLabel().getString() + " (" + spd + " m/s)"),
                    bx + 22, by + 5, bw - 36, OritechTheme.CYAN_BRIGHT, false);
        }
        text.line(g, font, Component.literal("▾"), bx + bw - 11, by + 5, 9, OritechTheme.ORANGE_BRIGHT, false);
    }
}
