package com.justenoughoritech.compat.emi;

import com.justenoughoritech.JustEnoughOritech;
import com.justenoughoritech.accel.AcceleratorParts;
import com.justenoughoritech.client.AcceleratorSimulatorWidget;
import com.justenoughoritech.client.SimulatorPanel;
import com.justenoughoritech.client.SimulatorWidget;
import dev.emi.emi.api.EmiApi;
import dev.emi.emi.api.EmiEntrypoint;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.EmiRecipeCategory;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.widget.Bounds;
import dev.emi.emi.api.widget.Widget;
import dev.emi.emi.api.widget.WidgetHolder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

@EmiEntrypoint
public final class EmiIntegration implements EmiPlugin {
    private static volatile Page reactor;
    private static volatile Page accelerator;

    @Override public void register(EmiRegistry registry) {
        reactor = registerPage(registry, false, List.of("oritech:reactor_controller"));
        accelerator = registerPage(registry, true, List.of(AcceleratorParts.CONTROLLER_BLOCK,
                AcceleratorParts.RING_BLOCK, AcceleratorParts.MOTOR_BLOCK, AcceleratorParts.SENSOR_BLOCK,
                AcceleratorParts.COLLECTOR_BLOCK));
    }

    private static Page registerPage(EmiRegistry registry, boolean accel, List<String> parts) {
        var stacks = parts.stream().map(ResourceLocation::parse).map(BuiltInRegistries.ITEM::get)
                .filter(item -> item != Items.AIR).map(EmiStack::of).toList();
        if (stacks.isEmpty()) return null;
        String name = accel ? "accelerator" : "reactor";
        var category = new EmiRecipeCategory(ResourceLocation.fromNamespaceAndPath(
                JustEnoughOritech.MOD_ID, name + "_simulator"), stacks.getFirst()) {
            @Override public Component getName() {
                return Component.translatable("jei.just_enough_oritech." + name + ".category");
            }
        };
        registry.addCategory(category);
        stacks.forEach(stack -> registry.addWorkstation(category, stack));
        var page = new Page(category, accel, stacks);
        registry.addRecipe(page);
        return page;
    }

    public static boolean open(boolean accel) {
        Page page = accel ? accelerator : reactor;
        if (page == null) return false;
        EmiApi.displayRecipe(page);
        return true;
    }

    public static void showRecipe(ItemStack stack) { EmiApi.displayRecipes(EmiStack.of(stack)); }

    /** Synthetic lookup entries only. Never offer a simulator as a way to craft a controller. */
    private record Page(EmiRecipeCategory category, boolean accel, List<EmiStack> parts) implements EmiRecipe {
        @Override public EmiRecipeCategory getCategory() { return category; }
        @Override public ResourceLocation getId() { return category.getId().withPrefix("/"); }
        @Override public List<EmiIngredient> getInputs() { return List.copyOf(parts); }
        @Override public List<EmiStack> getOutputs() { return parts; }
        @Override public boolean supportsRecipeTree() { return false; }
        @Override public boolean hideCraftable() { return true; }
        @Override public int getDisplayWidth() {
            return accel ? AcceleratorSimulatorWidget.displayWidth() : SimulatorWidget.displayWidth();
        }
        @Override public int getDisplayHeight() {
            return accel ? AcceleratorSimulatorWidget.displayHeight() : SimulatorWidget.displayHeight();
        }
        @Override public void addWidgets(WidgetHolder holder) {
            var panel = accel ? (SimulatorPanel) new AcceleratorSimulatorWidget() : new SimulatorWidget();
            holder.add(new PanelWidget(panel, holder, getDisplayWidth(), getDisplayHeight()));
        }
    }

    /** EMI can cap available page height. Apply the same transform to drawing and tooltip lookup. */
    private static final class PanelWidget extends Widget {
        private final SimulatorPanel panel;
        private final Bounds bounds;
        private final float scale;
        private final int left;
        private int lastTick = -1;

        PanelWidget(SimulatorPanel panel, WidgetHolder holder, int width, int height) {
            this.panel = panel;
            scale = Math.min(1f, Math.min(holder.getWidth() / (float) width, holder.getHeight() / (float) height));
            left = (holder.getWidth() - Math.round(width * scale)) / 2;
            bounds = new Bounds(left, 0, Math.round(width * scale), Math.round(height * scale));
        }
        @Override public Bounds getBounds() { return bounds; }

        @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
            int tick = Minecraft.getInstance().gui.getGuiTicks();
            if (lastTick != tick) {
                lastTick = tick;
                panel.tick();
            }
            graphics.pose().pushPose();
            try {
                graphics.pose().translate(left, 0, 0);
                graphics.pose().scale(scale, scale, 1);
                panel.drawWidget(graphics, (mouseX - left) / scale, mouseY / scale);
            } finally {
                graphics.pose().popPose();
            }
        }
        @Override public List<ClientTooltipComponent> getTooltip(int x, int y) {
            var list = new ArrayList<ClientTooltipComponent>();
            panel.getTooltip(c -> list.add(ClientTooltipComponent.create(c.getVisualOrderText())),
                    (x - left) / scale, y / scale);
            return list;
        }
    }
}
