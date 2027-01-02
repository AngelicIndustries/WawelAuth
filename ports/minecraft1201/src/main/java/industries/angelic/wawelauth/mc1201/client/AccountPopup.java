package industries.angelic.wawelauth.mc1201.client;

import static industries.angelic.wawelauth.client.gui.PopupPalette.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

abstract class AccountPopup extends PopupScreen {
    private final Screen parent;
    protected int left, top, inner, bottom;

    AccountPopup(Screen parent, String title) {
        super(Component.literal(title));
        this.parent = parent;
    }

    protected void frame(int contentHeight) {
        inner = Math.min(240, width - 4 * FORM_PADDING);
        left = (width - inner) / 2;
        top = (height - contentHeight) / 2;
        bottom = top + contentHeight;
    }

    protected Button button(int x, int y, int w, String label, boolean primary, Runnable action) {
        return addRenderableWidget(new Button(x, y, w, CONTROL_HEIGHT, Component.literal(label),
            ignored -> action.run(), supplier -> supplier.get()) {
            @Override
            public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
                boolean hover = minecraft.screen == AccountPopup.this && isHoveredOrFocused();
                int color = !active ? BUTTON_DISABLED : primary ? (hover ? SELECTED_HOVER : SELECTED)
                    : (hover ? BUTTON_HOVER : BUTTON_IDLE);
                g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), color);
                var font = Minecraft.getInstance().font;
                g.drawCenteredString(font, font.plainSubstrByWidth(getMessage().getString(), getWidth() - 6),
                    getX() + getWidth() / 2, getY() + (getHeight() - 8) / 2, active ? TEXT_PRIMARY : TEXT_DISABLED);
            }
        });
    }

    protected void feedback(GuiGraphics g, String message, int y, int color) {
        for (var line : font.split(Component.literal(message), inner).stream().limit(2).toList()) {
            g.drawString(font, line, left, y, color);
            y += font.lineHeight;
        }
    }

    @Override
    public void onClose() {
        returnTo(parent);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        backdrop(g, partialTick);
        int x = left - FORM_PADDING, y = top - FORM_PADDING;
        g.fill(x, y, left + inner + FORM_PADDING, bottom + FORM_PADDING, BORDER);
        g.fill(x + 1, y + 1, left + inner + FORM_PADDING - 1, bottom + FORM_PADDING - 1, SURFACE);
        g.drawString(font, font.plainSubstrByWidth(title.getString(), inner), left, top, THEME_LIGHTER);
        content(g);
        super.render(g, mouseX, mouseY, partialTick);
    }

    protected abstract void content(GuiGraphics graphics);
}
