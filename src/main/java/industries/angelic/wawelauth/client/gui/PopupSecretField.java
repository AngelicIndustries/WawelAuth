package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;

import industries.angelic.angellib.util.GuiText;

/** Vanilla editing and masking with the manager's field inset, accent and visibility control. */
final class PopupSecretField extends VanillaSecretField {

    private static final ResourceLocation EYE = new ResourceLocation("wawelauth", "textures/gui/password_eye.png");
    private static final int INSET = 4;
    private static final int EYE_WIDTH = 18;
    private int left, top, right;
    private boolean eye;
    private String hint;

    PopupSecretField(FontRenderer font) {
        super(font);
        setEnableBackgroundDrawing(false);
    }

    void place(int x, int y, int size, String key, boolean showEye) {
        left = x;
        top = y;
        right = left + size;
        eye = showEye;
        hint = GuiText.tr(key);
        xPosition = left + INSET;
        yPosition = top + 5;
        width = size - INSET * 2 - (eye ? EYE_WIDTH : 0);
        setSelectionPos(getSelectionEnd());
    }

    private boolean contains(int x, int y) {
        return x >= left && x < right && y >= top && y < top + PopupFrame.CONTROL_HEIGHT;
    }

    @Override
    public void mouseClicked(int x, int y, int button) {
        if (!contains(x, y)) {
            setFocused(false);
        } else if (eye && button == 0 && x >= right - EYE_WIDTH) {
            setFocused(true);
            reveal(!revealed());
        } else {
            super.mouseClicked(Math.max(xPosition, Math.min(x, xPosition + width - 1)), yPosition, button);
        }
    }

    void draw(Minecraft mc, int x, int y) {
        boolean hover = contains(x, y);
        int bottom = top + PopupFrame.CONTROL_HEIGHT;
        Gui.drawRect(left, top, right, bottom, hover ? PopupFrame.FIELD_HOVER : PopupFrame.FIELD);
        Gui.drawRect(left, bottom - 1, right, bottom, PopupFrame.accent());
        if (value().isEmpty()) {
            // Vanilla draws an underscore into the first letter of an empty field's hint.
            if (isFocused())
                Gui.drawRect(xPosition - 1, yPosition - 1, xPosition, yPosition + 9, PopupFrame.TEXT_PRIMARY);
            mc.fontRenderer.drawString(hint, xPosition + (isFocused() ? 1 : 0), yPosition, PopupFrame.TEXT_SECONDARY);
        } else {
            drawTextBox();
        }
        if (eye) {
            float color = hover && x >= right - EYE_WIDTH ? 1f : 0.88f;
            GL11.glColor4f(color, color, color, 1f);
            mc.getTextureManager()
                .bindTexture(EYE);
            Gui.func_152125_a(right - 15, top + 3, revealed() ? 0 : 24, 0, 24, 24, 12, 12, 48, 24);
            GL11.glColor4f(1f, 1f, 1f, 1f);
        }
    }
}
