package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiTextField;

/** Keep vanilla's caret, selection and horizontal scrolling inside the padded text area. */
class StandaloneField extends GuiTextField {

    private static final int INSET = 4;
    private final FontRenderer font;
    private String hint;
    private int left, top, right;

    StandaloneField(FontRenderer font, String hint) {
        super(font, 0, 0, 0, PopupFrame.CONTROL_HEIGHT);
        this.font = font;
        this.hint = hint;
        setEnableBackgroundDrawing(false);
        setTextColor(PopupFrame.TEXT_PRIMARY);
    }

    final void hint(String hint) {
        this.hint = hint;
    }

    int trailingWidth() {
        return 0;
    }

    final void place(int x, int y, int size) {
        int inner = Math.max(1, size - INSET * 2 - trailingWidth());
        if (x == left && y == top && size == right - left && width == inner) return;
        left = x;
        top = y;
        right = x + size;
        xPosition = x + INSET;
        yPosition = y + 5;
        width = inner;
        setSelectionPos(getSelectionEnd());
    }

    final boolean contains(int x, int y) {
        return x >= left && x < right && y >= top && y < top + PopupFrame.CONTROL_HEIGHT;
    }

    final boolean overControl(int x, int y) {
        return contains(x, y) && x >= right - trailingWidth();
    }

    @Override
    public void mouseClicked(int x, int y, int button) {
        if (contains(x, y)) {
            super.mouseClicked(Math.max(xPosition, Math.min(x, xPosition + width - 1)), yPosition, button);
        } else {
            setFocused(false);
        }
    }

    final void draw(int mouseX, int mouseY) {
        int bottom = top + PopupFrame.CONTROL_HEIGHT;
        int fill = contains(mouseX, mouseY) ? PopupFrame.FIELD_HOVER : PopupFrame.FIELD;
        Gui.drawRect(left, top, right, bottom, fill);
        Gui.drawRect(left, bottom - 1, right, bottom, PopupFrame.accent());
        if (getText().isEmpty() && !hint.isEmpty()) {
            // Vanilla's empty caret would obscure the first letter of the hint.
            if (isFocused())
                Gui.drawRect(xPosition - 1, yPosition - 1, xPosition, yPosition + 9, PopupFrame.TEXT_PRIMARY);
            font.drawString(
                GuiText.ellipsizeToPixelWidth(hint, width + INSET - 1),
                xPosition,
                yPosition,
                PopupFrame.TEXT_SECONDARY);
        } else {
            drawTextBox();
        }
        if (trailingWidth() > 0) drawControl(right, top, overControl(mouseX, mouseY));
    }

    void drawControl(int right, int top, boolean hover) {}
}
