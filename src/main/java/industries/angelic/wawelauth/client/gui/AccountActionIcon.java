package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;

/** Shared sprite coordinates for the account manager and vanilla pause menu. */
enum AccountActionIcon {

    LOGIN(0),
    REGISTER(1),
    REAUTH(2),
    CREDENTIALS(3),
    REMOVE(4),
    TRUST(5),
    FINGERPRINT(6);

    static final String PATH = "gui/account-action-icons";
    static final int SIZE = 12;
    static final int SHEET_WIDTH = SIZE * 7;
    private static final ResourceLocation TEXTURE = new ResourceLocation("wawelauth", "textures/" + PATH + ".png");

    final int u;

    AccountActionIcon(int index) {
        u = index * SIZE;
    }

    void drawWithShadow(Minecraft mc, int x, int y, int color) {
        mc.getTextureManager()
            .bindTexture(TEXTURE);
        // Match the one-pixel shadow on the vanilla pause menu labels.
        draw(x + 1, y + 1, 0xFF000000 | ((color & 0xFCFCFC) >> 2));
        draw(x, y, color);
        GL11.glColor4f(1f, 1f, 1f, 1f);
    }

    void draw(Minecraft mc, int x, int y, int color) {
        mc.getTextureManager()
            .bindTexture(TEXTURE);
        draw(x, y, color);
        GL11.glColor4f(1, 1, 1, 1);
    }

    private void draw(int x, int y, int color) {
        GL11.glColor4ub((byte) (color >> 16), (byte) (color >> 8), (byte) color, (byte) (color >> 24));
        Gui.func_146110_a(x, y, u, 0, SIZE, SIZE, SHEET_WIDTH, SIZE);
    }
}
