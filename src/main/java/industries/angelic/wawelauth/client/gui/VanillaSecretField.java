package industries.angelic.wawelauth.client.gui;

import java.util.Arrays;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.util.ChatAllowedCharacters;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;

/** Keep the vanilla cursor, selection and scroll calculations on the displayed characters. */
class VanillaSecretField extends StandaloneField {

    private static final ResourceLocation EYE = new ResourceLocation("wawelauth", "textures/gui/password_eye.png");
    private boolean eye = true;

    private String value = "";
    private boolean revealed;

    VanillaSecretField(FontRenderer font) {
        this(font, "");
    }

    VanillaSecretField(FontRenderer font, String hint) {
        super(font, hint);
        setMaxStringLength(128);
    }

    final void showControl(boolean visible) {
        eye = visible;
    }

    @Override
    int trailingWidth() {
        return eye ? PopupFrame.CONTROL_HEIGHT : 0;
    }

    @Override
    public void mouseClicked(int x, int y, int button) {
        if (button == 0 && overControl(x, y)) {
            setFocused(true);
            reveal(!revealed);
        } else super.mouseClicked(x, y, button);
    }

    @Override
    void drawControl(int right, int top, boolean hover) {
        float color = hover ? 1f : 0.88f;
        GL11.glColor4f(color, color, color, 1f);
        Minecraft.getMinecraft()
            .getTextureManager()
            .bindTexture(EYE);
        Gui.func_152125_a(right - 17, top + 3, revealed ? 0 : 24, 0, 24, 24, 12, 12, 48, 24);
        GL11.glColor4f(1f, 1f, 1f, 1f);
    }

    String value() {
        return value;
    }

    boolean revealed() {
        return revealed;
    }

    void reveal(boolean show) {
        if (revealed == show) return;
        int cursor = getCursorPosition();
        int selection = getSelectionEnd();
        revealed = show;
        setText(value);
        setCursorPosition(cursor);
        setSelectionPos(selection);
    }

    void clear() {
        revealed = false;
        setText("");
    }

    @Override
    public void setText(String text) {
        value = text.substring(0, Math.min(text.length(), getMaxStringLength()));
        if (revealed) {
            super.setText(value);
        } else {
            char[] mask = new char[value.length()];
            Arrays.fill(mask, '*');
            super.setText(new String(mask));
        }
    }

    @Override
    public void writeText(String text) {
        String allowed = ChatAllowedCharacters.filerAllowedCharacters(text);
        int start = Math.min(getCursorPosition(), getSelectionEnd());
        int end = Math.max(getCursorPosition(), getSelectionEnd());
        int count = Math.min(allowed.length(), getMaxStringLength() - value.length() + end - start);
        setText(value.substring(0, start) + allowed.substring(0, count) + value.substring(end));
        setCursorPosition(start + count);
    }

    @Override
    public void deleteFromCursor(int count) {
        if (getCursorPosition() == getSelectionEnd()) setSelectionPos(getCursorPosition() + count);
        writeText("");
    }
}
