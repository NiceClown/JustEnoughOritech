package com.justenoughoritech.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenPosition;
import net.minecraft.network.chat.Component;

/** Shared simulator surface. Do not expose optional viewer classes in its signatures. */
public interface SimulatorPanel {
    @FunctionalInterface
    interface Tooltip { void add(Component text); }

    ScreenPosition getPosition();
    void drawWidget(GuiGraphics graphics, double mouseX, double mouseY);
    void getTooltip(Tooltip tooltip, double mouseX, double mouseY);
    void tick();
}
