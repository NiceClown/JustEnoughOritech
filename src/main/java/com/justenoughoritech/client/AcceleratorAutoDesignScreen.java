package com.justenoughoritech.client;

import com.justenoughoritech.accel.AcceleratorConfig;
import com.justenoughoritech.accel.AcceleratorDesigner;
import com.justenoughoritech.network.ReactorConfigPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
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
    private static final int PANEL_W = 356, PANEL_H = 234;

    private final Screen parent;
    private final TextViewport text = new TextViewport();
    private int left, top;

    private AcceleratorDesigner.GoalMode goalMode;
    private int recipeIndex;
    private AcceleratorDesigner.InjectionPlan injectionPlan;
    private AcceleratorDesigner.Priority priority;
    private boolean includeSensor;
    private boolean includeTachyon;
    private boolean includeRedstone;

    // Draft field values preserved across child-screen (TargetPicker) init() re-entries
    private String speedDraft;
    private String timeSecDraft;
    private String maxLapsDraft;
    private String maxMotorsDraft;
    private String maxFootprintDraft;

    private EditBox speedBox, timeSecBox, maxLapsBox, maxMotorsBox, maxFootprintBox;
    private OritechButton goalBtn, targetPickerBtn, planBtn, priorityBtn, sensorBtn, tachyonBtn, redstoneBtn;
    private Component errorText = Component.empty();

    record InitialDraft(
            AcceleratorDesigner.GoalMode goalMode,
            int recipeIndex,
            int targetSpeed,
            AcceleratorDesigner.InjectionPlan injectionPlan,
            AcceleratorDesigner.Priority priority,
            boolean includeSensor,
            boolean includeTachyon,
            boolean includeRedstone,
            String timeSecDraft,
            String maxLapsDraft,
            String maxMotorsDraft,
            String maxFootprintDraft
    ) {}

    static InitialDraft resolveInitialDraft(AcceleratorWorkbench wb) {
        var prev = wb.lastRequest;
        var mode = wb.goalMode != null ? wb.goalMode : AcceleratorDesigner.GoalMode.COLLISION_RECIPE;
        int recipeIdx = wb.selectedRecipeIndex;
        int initSpeed = Math.max(1, wb.effectiveTargetSpeed());
        var plan = switch (wb.injectionMode) {
            case DELAYED_COLLIDER -> AcceleratorDesigner.InjectionPlan.AUTO_DELAYED;
            case SIMULTANEOUS_COLLIDER -> AcceleratorDesigner.InjectionPlan.SIMULTANEOUS;
            case SINGLE_BEAM_SWITCH -> AcceleratorDesigner.InjectionPlan.SWITCH_EJECTOR;
            case SINGLE_BEAM_LOOP -> (prev != null && prev.goalMode() == mode)
                    ? prev.injectionPlan()
                    : AcceleratorDesigner.Request.defaultPlan(mode);
        };
        var prio = prev != null ? prev.priority() : AcceleratorDesigner.Priority.BALANCED;
        boolean redstone = prev != null && wb.lastDesignResult != null
                ? prev.includeRedstone()
                : ClientPreferences.INSTANCE.autoDesignRedstone();
        boolean sensor = redstone && plan != AcceleratorDesigner.InjectionPlan.SIMULTANEOUS
                ? true
                : (prev == null || prev.includeSensor());
        boolean tachyon = prev != null && prev.includeTachyonCollectors();
        String timeSec = prev != null && prev.maxRampTicks() > 0 ? Integer.toString(Math.max(1, prev.maxRampTicks() / 20)) : "";
        String maxLaps = prev != null && prev.maxLaps() > 0 ? Integer.toString(prev.maxLaps()) : "";
        String maxMotors = prev != null && prev.maxMotors() > 0 ? Integer.toString(prev.maxMotors()) : "";
        String maxFootprint = prev != null ? Integer.toString(prev.maxFootprint()) : "64";
        return new InitialDraft(mode, recipeIdx, initSpeed, plan, prio, sensor, tachyon, redstone,
                timeSec, maxLaps, maxMotors, maxFootprint);
    }

    public AcceleratorAutoDesignScreen(Screen parent) {
        super(tr("accel.auto_title"));
        this.parent = parent;
        var draft = resolveInitialDraft(WB);
        this.goalMode = draft.goalMode();
        this.recipeIndex = draft.recipeIndex();
        this.injectionPlan = draft.injectionPlan();
        this.priority = draft.priority();
        this.includeSensor = draft.includeSensor();
        this.includeTachyon = draft.includeTachyon();
        this.includeRedstone = draft.includeRedstone();
        this.speedDraft = Integer.toString(draft.targetSpeed());
        this.timeSecDraft = draft.timeSecDraft();
        this.maxLapsDraft = draft.maxLapsDraft();
        this.maxMotorsDraft = draft.maxMotorsDraft();
        this.maxFootprintDraft = draft.maxFootprintDraft();
    }

    @Override
    protected void init() {
        super.init();
        left = (width - PANEL_W) / 2;
        top = Math.max(2, (height - PANEL_H) / 2);

        // Row 1: Goal Mode + Clickable Scrollable Target Picker Button (replaces < > arrows)
        goalBtn = addRenderableWidget(new OritechButton(
                left + 8, top + 31, 134, 17,
                goalLabel(), OritechTheme.ButtonStyle.DARK, tr("accel.auto.goal_tip"),
                b -> cycleGoal()));

        targetPickerBtn = addRenderableWidget(new OritechButton(
                left + 146, top + 31, 202, 17,
                Component.empty(), OritechTheme.ButtonStyle.DARK, tr("accel.picker.open_tip"),
                b -> openTargetPicker()));

        // Row 2: Target Speed/Energy + Injection Topology
        speedBox = addNumericBox(left + 8, top + 61, 98, 15, speedDraft, 6);
        speedBox.setResponder(v -> speedDraft = v);
        planBtn = addRenderableWidget(new OritechButton(
                left + 114, top + 61, 234, 15,
                planLabel(), OritechTheme.ButtonStyle.DARK, tr("accel.auto.plan_tip"),
                b -> cyclePlan()));

        // Row 3: Flexible Constraints (Max Time sec, Max Laps, Max Motors, Max Footprint)
        timeSecBox = addNumericBox(left + 8, top + 90, 78, 15, timeSecDraft, 4);
        timeSecBox.setResponder(v -> timeSecDraft = v);
        maxLapsBox = addNumericBox(left + 94, top + 90, 78, 15, maxLapsDraft, 4);
        maxLapsBox.setResponder(v -> maxLapsDraft = v);
        maxMotorsBox = addNumericBox(left + 180, top + 90, 78, 15, maxMotorsDraft, 3);
        maxMotorsBox.setResponder(v -> maxMotorsDraft = v);
        maxFootprintBox = addNumericBox(left + 266, top + 90, 82, 15, maxFootprintDraft, 3);
        maxFootprintBox.setResponder(v -> maxFootprintDraft = v);

        timeSecBox.setHint(tr("accel.auto.auto_hint"));
        maxLapsBox.setHint(tr("accel.auto.auto_hint"));
        maxMotorsBox.setHint(tr("accel.auto.auto_hint"));

        // Row 4: Optimization Priority + Optional Modules
        priorityBtn = addRenderableWidget(new OritechButton(
                left + 8, top + 118, 126, 15,
                priorityLabel(), OritechTheme.ButtonStyle.DARK, tr("accel.auto.priority_tip"),
                b -> cyclePriority()));

        sensorBtn = addRenderableWidget(new OritechButton(
                left + 140, top + 118, 100, 15,
                sensorLabel(), includeSensor ? OritechTheme.ButtonStyle.GREEN : OritechTheme.ButtonStyle.DARK,
                tr("accel.auto.sensor_tip"),
                b -> {
                    includeSensor = !includeSensor;
                    if (!includeSensor && includeRedstone && injectionPlan != AcceleratorDesigner.InjectionPlan.SIMULTANEOUS) {
                        includeRedstone = false;
                        ClientPreferences.INSTANCE.setAutoDesignRedstone(false);
                    }
                    refreshButtons();
                }));

        tachyonBtn = addRenderableWidget(new OritechButton(
                left + 244, top + 118, 104, 15,
                tachyonLabel(), includeTachyon ? OritechTheme.ButtonStyle.GREEN : OritechTheme.ButtonStyle.DARK,
                tr("accel.auto.tachyon_tip"),
                b -> {
                    includeTachyon = !includeTachyon;
                    refreshButtons();
                }));

        // Row 5: Plug-and-Play Vanilla Auto-Redstone Toggle
        redstoneBtn = addRenderableWidget(new OritechButton(
                left + 8, top + 136, PANEL_W - 16, 16,
                redstoneLabel(), includeRedstone ? OritechTheme.ButtonStyle.GREEN : OritechTheme.ButtonStyle.DARK,
                tr("accel.auto.redstone_tip"),
                b -> {
                    includeRedstone = !includeRedstone;
                    if (includeRedstone && injectionPlan != AcceleratorDesigner.InjectionPlan.SIMULTANEOUS) {
                        includeSensor = true;
                    }
                    ClientPreferences.INSTANCE.setAutoDesignRedstone(includeRedstone);
                    refreshButtons();
                }));

        // Bottom actions
        addRenderableWidget(new OritechButton(
                left + 8, top + 209, 168, 18,
                tr("accel.auto.build"), OritechTheme.ButtonStyle.ORANGE, tr("accel.auto.build_tip"),
                b -> submit()));
        addRenderableWidget(new OritechButton(
                left + 182, top + 209, 166, 18,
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
            speedDraft = Integer.toString(rc.recipe().energyJoules());
            if (speedBox != null) speedBox.setValue(speedDraft);
            if (injectionPlan == AcceleratorDesigner.InjectionPlan.SWITCH_EJECTOR) {
                injectionPlan = AcceleratorDesigner.InjectionPlan.AUTO_DELAYED;
            }
        } else if (choice instanceof AcceleratorTargetPickerScreen.TargetChoice.SpecialChoice sc) {
            goalMode = sc.mode();
            speedDraft = Integer.toString(sc.speedMetersPerSec());
            if (speedBox != null) speedBox.setValue(speedDraft);
            if (sc.mode() == AcceleratorDesigner.GoalMode.BLACK_HOLE) {
                injectionPlan = AcceleratorDesigner.InjectionPlan.SWITCH_EJECTOR;
            } else if (sc.mode() == AcceleratorDesigner.GoalMode.NETHER_PORTAL
                    || sc.mode() == AcceleratorDesigner.GoalMode.END_PORTAL) {
                if (injectionPlan == AcceleratorDesigner.InjectionPlan.SWITCH_EJECTOR) {
                    injectionPlan = AcceleratorDesigner.InjectionPlan.AUTO_DELAYED;
                }
            }
        }
        refreshButtons();
    }

    private void cycleGoal() {
        var vals = AcceleratorDesigner.GoalMode.values();
        AcceleratorConfig cfg = ClientRuntimeConfig.acceleratorConfig();
        for (int tries = 0; tries < vals.length; tries++) {
            goalMode = vals[(goalMode.ordinal() + 1) % vals.length];
            if (cfg.isSpecialGoalEnabled(goalMode)) break;
        }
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
                speedDraft = Integer.toString(cfg.requiredNetherPortalEnergy());
                speedBox.setValue(speedDraft);
                if (injectionPlan == AcceleratorDesigner.InjectionPlan.SWITCH_EJECTOR) {
                    injectionPlan = AcceleratorDesigner.InjectionPlan.AUTO_DELAYED;
                }
            }
            case END_PORTAL -> {
                speedDraft = Integer.toString(cfg.requiredEndPortalEnergy());
                speedBox.setValue(speedDraft);
                if (injectionPlan == AcceleratorDesigner.InjectionPlan.SWITCH_EJECTOR) {
                    injectionPlan = AcceleratorDesigner.InjectionPlan.AUTO_DELAYED;
                }
            }
            case BLACK_HOLE -> {
                speedDraft = Integer.toString(cfg.requiredBlackHoleSpeed());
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
        if (includeRedstone && injectionPlan != AcceleratorDesigner.InjectionPlan.SIMULTANEOUS) {
            includeSensor = true;
        }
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
        if (redstoneBtn != null) {
            redstoneBtn.setMessage(redstoneLabel());
            redstoneBtn.setStyle(includeRedstone ? OritechTheme.ButtonStyle.GREEN : OritechTheme.ButtonStyle.DARK);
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

    private Component redstoneLabel() {
        return tr(includeRedstone ? "accel.auto.redstone_on" : "accel.auto.redstone_off");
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
        configureForAutomation(targetSpeed, maxSec, maxLaps, prio, sensor, tachyon, includeRedstone);
    }

    public void configureForAutomation(int targetSpeed, int maxSec, int maxLaps,
                                       AcceleratorDesigner.Priority prio, boolean sensor, boolean tachyon,
                                       boolean redstone) {
        this.speedDraft = Integer.toString(targetSpeed);
        this.timeSecDraft = maxSec > 0 ? Integer.toString(maxSec) : "";
        this.maxLapsDraft = maxLaps > 0 ? Integer.toString(maxLaps) : "";
        this.priority = prio;
        this.includeRedstone = redstone;
        this.includeSensor = redstone && injectionPlan != AcceleratorDesigner.InjectionPlan.SIMULTANEOUS ? true : sensor;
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
        if (speed < 1 || speed > AcceleratorConfig.MAX_DESIGN_TARGET) {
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
                priority, includeSensor, includeTachyon, includeRedstone);
        ClientPreferences.INSTANCE.setAutoDesignRedstone(includeRedstone);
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
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0xA8101216);
        OritechTheme.panel(g, left, top, PANEL_W, PANEL_H);
        OritechTheme.headerBar(g, left + 1, top + 1, PANEL_W - 2, 19);
        text.line(g, font, title, left + 8, top + 6, PANEL_W - 16, OritechTheme.TEXT_LIGHT, false);

        // Row labels
        text.line(g, font, tr("accel.auto.goal_label"), left + 8, top + 22, 134, OritechTheme.TEXT_DARK, false);
        text.line(g, font, tr("accel.auto.recipe_label"), left + 146, top + 22, 202, OritechTheme.TEXT_DARK, false);

        text.line(g, font, tr("accel.auto.speed_label"), left + 8, top + 51, 102, OritechTheme.TEXT_DARK, false);
        text.line(g, font, tr("accel.auto.plan_label"), left + 114, top + 51, 234, OritechTheme.TEXT_DARK, false);

        text.line(g, font, tr("accel.auto.max_time"), left + 8, top + 80, 80, OritechTheme.TEXT_DARK, false);
        text.line(g, font, tr("accel.auto.max_laps"), left + 94, top + 80, 80, OritechTheme.TEXT_DARK, false);
        text.line(g, font, tr("accel.auto.max_motors"), left + 180, top + 80, 80, OritechTheme.TEXT_DARK, false);
        text.line(g, font, tr("accel.auto.max_footprint"), left + 266, top + 80, 84, OritechTheme.TEXT_DARK, false);

        text.line(g, font, tr("accel.auto.priority_label"), left + 8, top + 108, 126, OritechTheme.TEXT_DARK, false);
        text.line(g, font, tr("accel.auto.modules_label"), left + 140, top + 108, 208, OritechTheme.TEXT_DARK, false);

        // Live Physics & Feasibility Preview Box
        OritechTheme.inset(g, left + 8, top + 156, PANEL_W - 16, 48);
        int curSpeed = Math.max(1, parseInt(speedBox, WB.effectiveTargetSpeed()));
        int curMaxSec = parseInt(timeSecBox, 0);
        int curMaxLaps = parseInt(maxLapsBox, 0);
        int curMaxMotors = parseInt(maxMotorsBox, 0);
        int curMaxSize = Math.clamp(parseInt(maxFootprintBox, 64), 7, 128);
        var cfg = ClientRuntimeConfig.acceleratorConfig();
        var liveReq = new AcceleratorDesigner.Request(
                goalMode, curSpeed, injectionPlan,
                curMaxSec > 0 ? Math.min(20_000, curMaxSec * 20) : 0,
                curMaxLaps, curMaxMotors, curMaxSize,
                priority, includeSensor, includeTachyon, includeRedstone);
        var est = AcceleratorDesigner.estimateFeasibility(liveReq, cfg);
        int triggerComp = AcceleratorConfig.guaranteedTriggerComparator(curSpeed);
        text.line(g, font, tr("accel.auto.physics_preview_v2",
                est.minRingWidth(), est.minRingLength(),
                String.format(Locale.ROOT, "%.0f", Math.ceil(est.practicalMinSeconds())),
                triggerComp),
                left + 13, top + 161, PANEL_W - 26, OritechTheme.CYAN_BRIGHT, false);

        if (!errorText.getString().isEmpty()) {
            text.paragraph(g, font, errorText, left + 13, top + 173, PANEL_W - 26, 3, OritechTheme.STATUS_ALERT);
        } else if (est.footprintImpossible()) {
            text.paragraph(g, font, tr("accel.auto.warn_footprint",
                    curMaxSize, est.minRingWidth(), est.minRingLength()),
                    left + 13, top + 173, PANEL_W - 26, 3, OritechTheme.STATUS_ALERT);
        } else if (est.timeImpossible()) {
            text.paragraph(g, font, tr("accel.auto.warn_time_impossible",
                    curMaxSec, String.format(Locale.ROOT, "%.0f", Math.ceil(est.practicalMinSeconds()))),
                    left + 13, top + 173, PANEL_W - 26, 3, OritechTheme.STATUS_WARN);
        } else {
            text.paragraph(g, font, tr(includeRedstone ? "accel.auto.redstone_preview_hint" : "accel.auto.constraints_hint"),
                    left + 13, top + 173, PANEL_W - 26, 3, OritechTheme.TEXT_MUTED);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);

        // Overlay icon, target text, and dropdown indicator ON TOP of targetPickerBtn
        drawTargetPickerOverlay(g);
    }

    private void drawTargetPickerOverlay(GuiGraphics g) {
        int bx = left + 146, by = top + 31, bw = 202;
        var recipe = currentRecipe();
        if (goalMode == AcceleratorDesigner.GoalMode.COLLISION_RECIPE && recipe != null) {
            String countSuffix = recipe.outputCount() > 1 ? " ×" + recipe.outputCount() : "";
            ResourceLocation outId = ResourceLocation.tryParse(recipe.outputId());
            if (outId != null && BuiltInRegistries.ITEM.containsKey(outId)) {
                var stack = new ItemStack(BuiltInRegistries.ITEM.get(outId));
                g.renderFakeItem(stack, bx + 3, by + 1);
                text.line(g, font, Component.literal(stack.getHoverName().getString() + countSuffix + " (" + recipe.energyJoules() + " J)"),
                        bx + 22, by + 5, bw - 36, OritechTheme.TEXT_LIGHT, false);
            } else {
                text.line(g, font, Component.literal(recipe.outputId() + countSuffix + " (" + recipe.energyJoules() + " J)"),
                        bx + 6, by + 5, bw - 20, OritechTheme.TEXT_LIGHT, false);
            }
        } else {
            String iconId = switch (goalMode) {
                case NETHER_PORTAL -> "minecraft:obsidian";
                case END_PORTAL -> "minecraft:end_portal_frame";
                case BLACK_HOLE -> BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse("oritech:black_hole_block"))
                        ? "oritech:black_hole_block" : "minecraft:ender_eye";
                default -> "oritech:accelerator_sensor";
            };
            var icon = AcceleratorTargetPickerScreen.resolveIcon(iconId);
            if (!icon.isEmpty()) g.renderFakeItem(icon, bx + 3, by + 1);
            int spd = Math.max(1, parseInt(speedDraft, WB.effectiveTargetSpeed()));
            String unit = goalMode.isCollisionGoal() ? "J" : tr("accel.unit.ms").getString();
            text.line(g, font, Component.literal(goalLabel().getString() + " (" + spd + " " + unit + ")"),
                    bx + 22, by + 5, bw - 36, OritechTheme.CYAN_BRIGHT, false);
        }
        text.line(g, font, Component.literal("▾"), bx + bw - 11, by + 5, 9, OritechTheme.ORANGE_BRIGHT, false);
    }
}
