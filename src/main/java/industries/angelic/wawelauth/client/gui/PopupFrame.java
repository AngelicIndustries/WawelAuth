package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;

/** Shared by account screens and in-game prompts. Coordinates are in scaled GUI pixels. */
final class PopupFrame extends PopupPalette {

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
        background(screen, MENU_DIM);
    }

    private static void background(GuiScreen screen, int shade) {
        if (Minecraft.getMinecraft().theWorld != null) {
            screen.drawDefaultBackground();
            return;
        }
        Menu.PANORAMA.draw((Minecraft.getSystemTime() - Menu.START) / 50f);
        if (shade != 0) Gui.drawRect(0, 0, screen.width, screen.height, shade);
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

    static void beginScissor(Minecraft mc, int x, int y, int width, int height) {
        int scale = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight).getScaleFactor();
        GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(x * scale, mc.displayHeight - (y + height) * scale, width * scale, height * scale);
    }

    static void endScissor() {
        GL11.glPopAttrib();
    }

    static void draw(int x, int y, int width, int height) {
        Gui.drawRect(x, y, x + width, y + height, BORDER);
        Gui.drawRect(x + 1, y + 1, x + width - 1, y + height - 1, SURFACE);
    }
}
