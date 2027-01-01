package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.PopupPalette.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

abstract class AccountPopup extends Screen {
    protected final Screen parent;
    protected int left, top, inner, bottom, mouseX, mouseY;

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
        return button(x, y, w, CONTROL_HEIGHT, label, primary, action);
    }

    protected Button button(int x, int y, int w, int h, String label, boolean primary, Runnable action) {
        return addRenderableWidget(new Button(x, y, w, h, Component.literal(label),
            ignored -> action.run(), supplier -> supplier.get()) {
            @Override
            public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
                boolean hover = isHoveredOrFocused();
                int color = !active ? BUTTON_DISABLED : primary ? (hover ? SELECTED_HOVER : SELECTED)
                    : (hover ? BUTTON_HOVER : BUTTON_IDLE);
                g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), color);
                var font = Minecraft.getInstance().font;
                g.drawCenteredString(font, font.plainSubstrByWidth(getMessage().getString(), getWidth() - 6),
                    getX() + getWidth() / 2, getY() + (h - 8) / 2, active ? TEXT_PRIMARY : TEXT_DISABLED);
            }
        });
    }

    protected EditBox secret(int x, int y, int width, String hint) {
        var password = new EditBox(font, x, y, width, 12, Component.translatable(hint)) {
            @Override protected MutableComponent createNarrationMessage() { return Component.translatable(hint); }
            @Override public boolean keyPressed(int key, int scan, int modifiers) {
                if (isCopy(key) || isCut(key)) return true;
                return super.keyPressed(key, scan, modifiers);
            }
        };
        reveal(password, false);
        return password;
    }

    protected static String value(EditBox box) {
        return box == null ? "" : box.getValue();
    }

    protected void feedback(GuiGraphics g, String message, int y, int color) {
        for (var line : font.split(Component.literal(message), inner).stream().limit(2).toList()) {
            g.drawString(font, line, left, y, color);
            y += font.lineHeight;
        }
    }

    protected EditBox inputField(int y, String hint, String value, int limit, boolean masked) {
        return inputField(y, hint, value, limit, masked, inner);
    }

    protected EditBox inputField(int y, String hint, String value, int limit, boolean masked, int width) {
        var box = masked ? secret(left + 4, y + 5, width - 8, hint)
            : new EditBox(font, left + 4, y + 5, width - 8, 12, Component.translatable(hint));
        box.setBordered(false);
        box.setMaxLength(limit);
        box.setHint(box.getMessage());
        box.setValue(value);
        return addRenderableWidget(box);
    }

    private static final ResourceLocation EYE = ResourceLocation.fromNamespaceAndPath("wawelauth", "textures/gui/password_eye.png");

    protected EditBox passwordField(int y, String hint, String value) {
        var box = inputField(y, hint, value, 256, true, inner - CONTROL_HEIGHT);
        addRenderableWidget(Button.builder(Component.translatable("wawelauth.gui.common.toggle_password"), b -> {})
            .bounds(left + inner - CONTROL_HEIGHT, y, CONTROL_HEIGHT, CONTROL_HEIGHT).build(builder -> new Button(builder) {
                private boolean shown;

                @Override public void onPress() {
                    if (!box.active) return;
                    reveal(box, shown = !shown);
                    AccountPopup.this.setFocused(box);
                }

                @Override public void renderWidget(GuiGraphics g, int x, int y, float tick) {
                    g.blit(EYE, getX() + 3, getY() + 3, 12, 12, shown ? 0 : 24, 0, 24, 24, 48, 24);
                }
            }));
        return box;
    }

    protected void reveal(EditBox password, boolean show) {
        password.setFormatter((value, pos) -> FormattedCharSequence.forward(show ? value : "*".repeat(value.length()), Style.EMPTY));
    }

    protected void field(GuiGraphics g, EditBox field) {
        field(g, field, field.getWidth() + 8);
    }

    protected void field(GuiGraphics g, EditBox field, int inner) {
        int left = field.getX() - 4;
        int y = field.getY() - 5;
        g.fill(left, y, left + inner, y + CONTROL_HEIGHT, FIELD);
        g.fill(left, y + CONTROL_HEIGHT - 1, left + inner, y + CONTROL_HEIGHT, field.isFocused() ? 0xFF94E4D3 : FIELD_EDGE);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    protected String heading() { return title.getString(); }

    protected void small(GuiGraphics g, String value, int x, int y, int w, int color) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(.8f, .8f, 1);
        String text = font.width(value) <= w / .8f ? value
            : font.plainSubstrByWidth(value, (int) (w / .8f) - font.width("...")) + "...";
        g.drawString(font, text, 0, 0, color, false);
        g.pose().popPose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.mouseX = mouseX;
        this.mouseY = mouseY;
        drawPanel(g, partialTick);
        content(g);
        super.render(g, mouseX, mouseY, partialTick);
    }

    protected void drawPanel(GuiGraphics g, float partialTick) {
        renderBackground(g);
        g.fill(0, 0, width, height, 0x80000000);
        int x = left - FORM_PADDING, y = top - FORM_PADDING;
        g.fill(x, y, left + inner + FORM_PADDING, bottom + FORM_PADDING, BORDER);
        g.fill(x + 1, y + 1, left + inner + FORM_PADDING - 1, bottom + FORM_PADDING - 1, SURFACE);
        g.drawString(font, font.plainSubstrByWidth(heading(), inner), left, top, THEME_LIGHTER);
    }

    protected abstract void content(GuiGraphics graphics);
}
