package com.justenoughoritech.client;

import com.justenoughoritech.printer.BlueprintData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.List;

import static com.justenoughoritech.client.SimulatorWidget.tr;

/** Common surface, typography and blueprint column for the JEI simulators. */
final class SimulatorFrame {
    static final int W = 516, H = 232;
    static final int PANEL_Y = 39, PANEL_H = 187, TOOL_Y = PANEL_Y + 4, BUTTON_H = 16;
    static final int CARD_X = 424, CARD_W = 86;
    private final TextViewport viewport;

    SimulatorFrame(TextViewport viewport) {
        this.viewport = viewport;
    }

    void header(GuiGraphicsExtractor g, Component title, ClientRuntimeConfig.Compatibility compat, Component issue) {
        OritechTheme.panel(g, 0, 0, W, H);
        OritechTheme.headerBar(g, 1, 1, W - 2, 23);
        text(g, 8, 8, 158, title, OritechTheme.TEXT_LIGHT);
        var snapshot = ClientRuntimeConfig.snapshot();
        Component status = switch (compat) {
            case WAITING -> tr("waiting");
            case VERIFIED -> Component.literal(snapshot.oritechVersion());
            case UNVERIFIED -> tr("unverified_badge", snapshot.oritechVersion());
            case INCOMPATIBLE -> tr("incompatible", issue);
        };
        int statusColor = switch (compat) {
            case VERIFIED -> OritechTheme.STATUS_OK;
            case UNVERIFIED -> OritechTheme.STATUS_WARN;
            default -> OritechTheme.STATUS_ALERT;
        };
        text(g, 170, 8, 172, status, statusColor);
    }

    void blueprint(GuiGraphicsExtractor g, boolean accelerator, String name, boolean creative, int paperCount,
                   Component cardStatus, boolean cardStatusError, List<String> errors) {
        text(g, CARD_X + 4, 28, CARD_W - 8, tr("blueprint_card"), OritechTheme.TEXT_DARK);
        OritechTheme.subPanel(g, CARD_X, PANEL_Y, CARD_W, PANEL_H);
        Component activeName = name.isBlank() ? tr("blueprint_unnamed") : Component.literal(name);
        text(g, CARD_X + 5, TOOL_Y + 2, CARD_W - 10, activeName,
                name.isBlank() ? OritechTheme.TEXT_DARK_MUTED : OritechTheme.TEXT_DARK);

        Component supply = creative ? tr("blueprint_creative")
                : paperCount > 0 ? tr("blueprint_paper_count", paperCount) : tr("blueprint_no_paper");
        int supplyColor = creative || paperCount > 0 ? OritechTheme.TEXT_DARK_MUTED : OritechTheme.STATUS_ALERT_DARK;
        text(g, CARD_X + 5, 58, CARD_W - 10, supply, supplyColor);

        int boxY = 89;
        OritechTheme.inset(g, CARD_X + 4, boxY, CARD_W - 8, 56);
        var anchorOpt = ProjectionController.lockedAnchorFor(accelerator);
        if (anchorOpt.isPresent()) {
            var a = anchorOpt.get();
            text(g, CARD_X + 7, boxY + 4, CARD_W - 14, tr("blueprint_pos_locked"), OritechTheme.STATUS_OK);
            text(g, CARD_X + 7, boxY + 14, CARD_W - 14,
                    Component.literal(a.origin().getX() + "," + a.origin().getY() + "," + a.origin().getZ()),
                    OritechTheme.TEXT_LIGHT);
            text(g, CARD_X + 7, boxY + 24, CARD_W - 14,
                    tr("blueprint_rot_deg", BlueprintData.rotationDegrees(a.rotation())), OritechTheme.TEXT_MUTED);
        } else {
            paragraph(g, CARD_X + 7, boxY + 5, CARD_W - 14, 3, tr(accelerator ? "accel.ghost_auto_hint" : "blueprint_pos_auto"), OritechTheme.TEXT_MUTED);
        }

        int msgY = 150;
        if (cardStatus != null) {
            paragraph(g, CARD_X + 5, msgY, CARD_W - 10, 3, cardStatus,
                    cardStatusError ? OritechTheme.STATUS_ALERT_DARK : OritechTheme.STATUS_OK_DARK);
        } else if (!errors.isEmpty()) {
            paragraph(g, CARD_X + 5, msgY, CARD_W - 10, 3, Component.translatable(errors.getFirst()),
                    OritechTheme.STATUS_ALERT_DARK);
        } else {
            paragraph(g, CARD_X + 5, msgY, CARD_W - 10, 3,
                    tr(creative ? "astra.free_paper" : "blueprint_card_bench_hint"), OritechTheme.TEXT_DARK_MUTED);
        }
    }

    private void text(GuiGraphicsExtractor g, int x, int y, int width, Component label, int color) {
        viewport.line(g, Minecraft.getInstance().font, label, x, y, width, color, false);
    }

    private void paragraph(GuiGraphicsExtractor g, int x, int y, int width, int rows, Component label, int color) {
        viewport.paragraph(g, Minecraft.getInstance().font, label, x, y, width, rows, color);
    }
}
