package industries.angelic.wawelauth.client.gui;

import java.util.Arrays;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.util.ChatAllowedCharacters;

/** Keep the vanilla cursor, selection and scroll calculations on the displayed characters. */
final class VanillaSecretField extends GuiTextField {

    private String value = "";
    private boolean revealed;

    VanillaSecretField(FontRenderer font) {
        super(font, 0, 0, 0, 20);
        setMaxStringLength(128);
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
