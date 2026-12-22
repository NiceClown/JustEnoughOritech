package com.justenoughoritech.client;

import com.justenoughoritech.compat.emi.EmiIntegration;
import com.justenoughoritech.compat.jei.JEIPlugin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

import java.util.ArrayList;

/** Only resolve optional mod classes after checking which viewer is installed. */
public final class RecipeViewer {
    private RecipeViewer() {}

    public static void openSimulator() { open(false); }
    public static void openAcceleratorSimulator() { open(true); }

    private static void open(boolean accelerator) {
        if (ModList.get().isLoaded("emi") && EmiIntegration.open(accelerator)) return;
        if (ModList.get().isLoaded("jei") && JEIPlugin.isReady()) {
            if (accelerator) JEIPlugin.openAcceleratorSimulator();
            else JEIPlugin.openSimulator();
            return;
        }
        Minecraft.getInstance().setScreen(new Standalone(accelerator));
    }

    public static void showRecipe(ItemStack item) {
        if (item == null || item.isEmpty()) return;
        if (ModList.get().isLoaded("emi")) EmiIntegration.showRecipe(item);
        else if (ModList.get().isLoaded("jei")) JEIPlugin.showRecipe(item);
    }

    /** Keep blueprint editing and the hotkey available without a running viewer. */
    private static final class Standalone extends Screen {
        private final boolean accelerator;
        private SimulatorPanel panel;
        private int left, top;
        Standalone(boolean accelerator) {
            super(Component.translatable("jei.just_enough_oritech." + (accelerator ? "accelerator" : "reactor") + ".category"));
            this.accelerator = accelerator;
        }
        @Override protected void init() {
            panel = accelerator ? new AcceleratorSimulatorWidget() : new SimulatorWidget();
            left = (width - (accelerator ? AcceleratorSimulatorWidget.displayWidth() : SimulatorWidget.displayWidth())) / 2;
            top = (height - (accelerator ? AcceleratorSimulatorWidget.displayHeight() : SimulatorWidget.displayHeight())) / 2;
        }
        @Override public void tick() { panel.tick(); }
        @Override public boolean isPauseScreen() { return false; }
        @Override public void render(GuiGraphics graphics, int x, int y, float partialTick) {
            super.render(graphics, x, y, partialTick);
            graphics.pose().pushPose();
            try {
                graphics.pose().translate(left, top, 0);
                panel.drawWidget(graphics, x - left, y - top);
            } finally {
                graphics.pose().popPose();
            }
            var tip = new ArrayList<Component>();
            panel.getTooltip(tip::add, x - left, y - top);
            if (!tip.isEmpty()) graphics.renderComponentTooltip(font, tip, x, y);
        }
    }
}
