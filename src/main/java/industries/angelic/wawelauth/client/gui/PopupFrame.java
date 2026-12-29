package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;

import industries.angelic.angellib.gui.sodiumgui.SodiumGuiTheme;
import industries.angelic.angellib.util.GuiText;

/** Shared by the in-game login form and ModularUI panels. Coordinates are in scaled GUI pixels. */
final class PopupFrame {

    static final int SURFACE = 0xFF222426;
    static final int BORDER = 0xFF666A6D;

    static final int WARNING = 0xFFFF8C30;
    static final int DANGER = 0xFFFF5555;
    static final int THEME_LIGHTER = 0xFFCCFDEE;
    static final int TEXT_PRIMARY = 0xFFFFFFFF;
    static final int TEXT_SECONDARY = 0xFFAAAAAA;
    static final int TEXT_BUTTON_IDLE = 0xFFE0E0E0;
    static final int BUTTON_IDLE = 0xFF34383B;
    static final int BUTTON_HOVER = 0xFF42474B;
    static final int FIELD = 0x90000000;
    static final int FIELD_HOVER = 0xB0000000;
    static final int FORM_PADDING = 10;
    static final int FORM_GAP = 6;
    static final int BUTTON_DISABLED = 0xFF282B2D;
    static final int TEXT_DISABLED = 0xFF969C9F;
    static final int CONTROL_HEIGHT = 18;

    enum ButtonStyle {

        NORMAL(BUTTON_IDLE, BUTTON_HOVER, TEXT_BUTTON_IDLE, TEXT_PRIMARY),
        PRIMARY(0xFF2B4A43, 0xFF365C53, TEXT_BUTTON_IDLE, TEXT_PRIMARY),
        DANGER(BUTTON_IDLE, BUTTON_HOVER, 0xFFFF8989, 0xFFFFA6A6);

        final int background;
        final int hoverBackground;
        final int label;
        final int hoverLabel;

        ButtonStyle(int background, int hoverBackground, int label, int hoverLabel) {
            this.background = background;
            this.hoverBackground = hoverBackground;
            this.label = label;
            this.hoverLabel = hoverLabel;
        }
    }

    private PopupFrame() {}

    static int accent() {
        int color = SodiumGuiTheme.getDefault()
            .getAccentColor();
        return (color & 0xFF000000) == 0 ? color | 0xFF000000 : color;
    }

    /** Use the same palette for vanilla screens without loading ModularUI widgets. */
    static final class Button extends GuiButton {

        private final ButtonStyle style;
        boolean selected;

        Button(int id, int x, int y, int width, String label, ButtonStyle style) {
            super(id, x, y, width, CONTROL_HEIGHT, label);
            this.style = style;
        }

        @Override
        public void drawButton(Minecraft mc, int mouseX, int mouseY) {
            if (!visible) return;
            field_146123_n = mousePressed(mc, mouseX, mouseY);
            int fill = field_146123_n ? style.hoverBackground : style.background;
            int text = field_146123_n ? style.hoverLabel : style.label;
            if (selected) {
                fill = FIELD;
                text = THEME_LIGHTER;
            } else if (!enabled) {
                fill = BUTTON_DISABLED;
                text = TEXT_DISABLED;
            }
            drawRect(xPosition, yPosition, xPosition + width, yPosition + height, fill);
            if (selected) drawRect(xPosition, yPosition + height - 1, xPosition + width, yPosition + height, accent());
            String label = GuiText.ellipsizeToPixelWidth(displayString, width - 8);
            mc.fontRenderer.drawString(
                label,
                xPosition + (width - mc.fontRenderer.getStringWidth(label)) / 2,
                yPosition + (height - 8) / 2,
                text);
        }
    }

    static void draw(int x, int y, int width, int height) {
        Gui.drawRect(x, y, x + width, y + height, BORDER);
        Gui.drawRect(x + 1, y + 1, x + width - 1, y + height - 1, SURFACE);
    }
}
