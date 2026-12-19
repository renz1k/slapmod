package com.mrdim.slapmod.client;

import com.mrdim.slapmod.common.ChargedVariant;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import org.lwjgl.glfw.GLFW;

/**
 * Small switch window opened with Shift + the slap key. Lists both charged variants:
 * "Excalibur Morgan" first and "That Time I Got Reincarnated As A Slime" second.
 * Pick with a mouse click or keys 1 / 2; Esc closes the window.
 */
public final class ChargedVariantScreen extends Screen {
    private static final int PANEL_W = 304;
    private static final int PANEL_H = 116;
    private static final int BUTTON_W = 268;
    private static final int BUTTON_H = 20;

    private int panelLeft;
    private int panelTop;
    private Button morganButton;
    private Button slimeButton;

    public ChargedVariantScreen() {
        super(Component.translatable("screen.slapmod.variant.title"));
    }

    @Override
    protected void init() {
        panelLeft = (width - PANEL_W) / 2;
        panelTop = (height - PANEL_H) / 2;
        int bx = panelLeft + (PANEL_W - BUTTON_W) / 2;
        int by = panelTop + 28;
        morganButton = Button.builder(
                        Component.translatable("screen.slapmod.variant.excalibur_morgan"),
                        b -> select(ChargedVariant.EXCALIBUR_MORGAN))
                .bounds(bx, by, BUTTON_W, BUTTON_H)
                .build();
        slimeButton = Button.builder(
                        Component.translatable("screen.slapmod.variant.slime"),
                        b -> select(ChargedVariant.SLIME))
                .bounds(bx, by + 26, BUTTON_W, BUTTON_H)
                .build();
        addRenderableWidget(morganButton);
        addRenderableWidget(slimeButton);
    }

    @Override
    public void renderBackground(GuiGraphics graphics) {
        graphics.fillGradient(0, 0, width, height, 0xB80A1020, 0xD8050812);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        // Window panel with a blue frame.
        graphics.fill(panelLeft - 2, panelTop - 2, panelLeft + PANEL_W + 2, panelTop + PANEL_H + 2, 0xE0357FD0);
        graphics.fill(panelLeft, panelTop, panelLeft + PANEL_W, panelTop + PANEL_H, 0xF00B1526);
        graphics.fill(panelLeft + 4, panelTop + 22, panelLeft + PANEL_W - 4, panelTop + 23, 0x8047A4FF);

        // Highlight the currently remembered variant with a bright outline around its button.
        ChargedVariant selected = ChargedVariantState.getSelected();
        Button active = selected == ChargedVariant.SLIME ? slimeButton : morganButton;
        if (active != null) {
            int x0 = active.getX() - 2;
            int y0 = active.getY() - 2;
            int x1 = x0 + active.getWidth() + 4;
            int y1 = y0 + active.getHeight() + 4;
            int color = 0xFF62C8FF;
            graphics.fill(x0, y0, x1, y0 + 1, color);
            graphics.fill(x0, y1 - 1, x1, y1, color);
            graphics.fill(x0, y0, x0 + 1, y1, color);
            graphics.fill(x1 - 1, y0, x1, y1, color);
        }

        super.render(graphics, mouseX, mouseY, partialTick);

        graphics.drawCenteredString(font, title, width / 2, panelTop + 7, 0xFFD9F1FF);
        Component hint = Component.translatable("screen.slapmod.variant.hint");
        graphics.drawCenteredString(font, hint, width / 2, panelTop + PANEL_H - 15, 0xFF8FB9DD);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_1 || keyCode == GLFW.GLFW_KEY_KP_1) {
            select(ChargedVariant.EXCALIBUR_MORGAN);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_2 || keyCode == GLFW.GLFW_KEY_KP_2) {
            select(ChargedVariant.SLIME);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void select(ChargedVariant variant) {
        ChargedVariantState.setSelected(variant);
        if (minecraft != null && minecraft.getSoundManager() != null) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F));
        }
        onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
