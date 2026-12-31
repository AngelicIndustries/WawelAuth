package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;

final class LegacyActionIcons {

    private static final int SIZE = AccountActionIcon.SIZE, SHEET_WIDTH = AccountActionIcon.SHEET_WIDTH;
    private static final String PATH = AccountActionIcon.PATH;
    private static final ResourceLocation TEXTURE = new ResourceLocation("wawelauth", "textures/" + PATH + ".png");

    static void drawWithShadow(AccountActionIcon icon, Minecraft mc, int x, int y, int color) {
        mc.getTextureManager()
            .bindTexture(TEXTURE);
        // Match the one-pixel shadow on the vanilla pause menu labels.
        draw(icon, x + 1, y + 1, 0xFF000000 | ((color & 0xFCFCFC) >> 2));
        draw(icon, x, y, color);
        GL11.glColor4f(1f, 1f, 1f, 1f);
    }

    static void draw(AccountActionIcon icon, Minecraft mc, int x, int y, int color) {
        mc.getTextureManager()
            .bindTexture(TEXTURE);
        draw(icon, x, y, color);
        GL11.glColor4f(1, 1, 1, 1);
    }

    private static void draw(AccountActionIcon icon, int x, int y, int color) {
        GL11.glColor4ub((byte) (color >> 16), (byte) (color >> 8), (byte) color, (byte) (color >> 24));
        Gui.func_146110_a(x, y, icon.u, 0, SIZE, SIZE, SHEET_WIDTH, SIZE);
    }
}
