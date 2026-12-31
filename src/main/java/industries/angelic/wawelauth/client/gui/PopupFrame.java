package industries.angelic.wawelauth.client.gui;

import java.util.function.IntSupplier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;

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
    static final int SELECTED = 0xFF2B4A43;
    static final int SELECTED_HOVER = 0xFF365C53;
    static final int FIELD_EDGE = 0xFF585E60;
    static final int FIELD = 0x90000000;
    static final int FIELD_HOVER = 0xB0000000;
    static final int FORM_PADDING = 10;
    static final int FORM_GAP = 6;
    static final int BUTTON_DISABLED = 0xFF282B2D;
    static final int TEXT_DISABLED = 0xFF969C9F;
    static final int CONTROL_HEIGHT = 18;

    enum ButtonStyle {

        NORMAL(BUTTON_IDLE, BUTTON_HOVER, TEXT_BUTTON_IDLE, TEXT_PRIMARY),
        PRIMARY(SELECTED, SELECTED_HOVER, 0xFFE4F7F2, TEXT_PRIMARY),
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

    private static IntSupplier accent = () -> 0xFF94E4D3;

    private PopupFrame() {}

    /** Keep one menu panorama as the player opens and dismisses dialogs. Never cover a live world. */
    private static final class Menu {

        private static final VanillaPanoramaBackdrop PANORAMA = new VanillaPanoramaBackdrop(Minecraft.getMinecraft());
        private static final long START = Minecraft.getSystemTime();
    }

    static void managerBackground(GuiScreen screen) {
        background(screen, 0);
    }

    static void background(GuiScreen screen) {
        background(screen, 0x9C000000);
    }

    private static void background(GuiScreen screen, int shade) {
        if (Minecraft.getMinecraft().theWorld != null) {
            screen.drawDefaultBackground();
            return;
        }
        Menu.PANORAMA.draw((Minecraft.getSystemTime() - Menu.START) / 50f);
        if (shade != 0) Gui.drawRect(0, 0, screen.width, screen.height, shade);
    }

    static void row(int x, int y, int width, int height, boolean selected, boolean hover) {
        Gui.drawRect(x, y, x + width, y + height, selected ? 0x78000000 : hover ? 0xE0000000 : 0x30000000);
        if (selected) Gui.drawRect(x + width - 3, y, x + width, y + height, accent());
    }

    static void scrollbar(int x, int y, int height, int offset, int visible, int total) {
        if (total <= visible) return;
        int length = Math.max(5, height * visible / total);
        int start = y + (height - length) * offset / (total - visible);
        Gui.drawRect(x, y, x + 7, y + height, 0x96323232);
        Gui.drawRect(x, start, x + 7, start + length, 0x96646464);
    }

    static void text(String text, float x, float y, float scale, int color) {
        GL11.glPushMatrix();
        GL11.glTranslatef(x, y, 0);
        GL11.glScalef(scale, scale, 1);
        Minecraft.getMinecraft().fontRenderer.drawString(text, 0, 0, color);
        GL11.glPopMatrix();
    }

    static void texture(ResourceLocation texture, int x, int y, int width, int height, int color) {
        Minecraft.getMinecraft()
            .getTextureManager()
            .bindTexture(texture);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glColor4ub((byte) (color >> 16), (byte) (color >> 8), (byte) color, (byte) (color >> 24));
        Gui.func_146110_a(x, y, 0, 0, width, height, width, height);
        GL11.glColor4f(1, 1, 1, 1);
        GL11.glPopAttrib();
    }

    static void setAccent(IntSupplier source) {
        accent = source;
    }

    static void beginScissor(Minecraft mc, int x, int y, int width, int height) {
        int scale = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight).getScaleFactor();
        GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(x * scale, mc.displayHeight - (y + height) * scale, width * scale, height * scale);
    }

    static void endScissor() {
        GL11.glPopAttrib();
    }

    static int accent() {
        int color = accent.getAsInt();
        return (color & 0xFF000000) == 0 ? color | 0xFF000000 : color;
    }

    /** Use the same palette for vanilla screens without loading ModularUI widgets. */
    static final class Button extends GuiButton {

        private final ButtonStyle style;
        boolean selected;
        float textScale = 1;

        Button(int id, int x, int y, int width, String label, ButtonStyle style) {
            this(id, x, y, width, CONTROL_HEIGHT, label, style);
        }

        Button(int id, int x, int y, int width, int height, String label, ButtonStyle style) {
            super(id, x, y, width, height, label);
            this.style = style;
        }

        @Override
        public void drawButton(Minecraft mc, int mouseX, int mouseY) {
            if (!visible) return;
            field_146123_n = mousePressed(mc, mouseX, mouseY);
            int fill = field_146123_n ? style.hoverBackground : style.background;
            int text = field_146123_n ? style.hoverLabel : style.label;
            if (!enabled) {
                fill = BUTTON_DISABLED;
                text = TEXT_DISABLED;
            } else if (selected) {
                fill = field_146123_n ? SELECTED_HOVER : SELECTED;
                text = THEME_LIGHTER;
            }
            drawRect(xPosition, yPosition, xPosition + width, yPosition + height, fill);
            if (selected && enabled)
                drawRect(xPosition, yPosition + height - 1, xPosition + width, yPosition + height, accent());
            String label = GuiText.ellipsizeToPixelWidth(displayString, (int) ((width - 8) / textScale));
            PopupFrame.text(
                label,
                xPosition + (int) ((width - mc.fontRenderer.getStringWidth(label) * textScale) / 2),
                yPosition + (int) ((height - 8 * textScale) / 2),
                textScale,
                text);
        }
    }

    static void draw(int x, int y, int width, int height) {
        Gui.drawRect(x, y, x + width, y + height, BORDER);
        Gui.drawRect(x + 1, y + 1, x + width - 1, y + height - 1, SURFACE);
    }
}
