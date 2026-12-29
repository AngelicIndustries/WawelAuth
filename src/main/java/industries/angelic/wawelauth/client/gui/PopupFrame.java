package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.gui.Gui;

/** Shared by the in-game login form and ModularUI panels. Coordinates are in scaled GUI pixels. */
final class PopupFrame {

    static final int SURFACE = 0xFF222426;
    static final int BORDER = 0xFF666A6D;

    private PopupFrame() {}

    static void draw(int x, int y, int width, int height) {
        Gui.drawRect(x, y, x + width, y + height, BORDER);
        Gui.drawRect(x + 1, y + 1, x + width - 1, y + height - 1, SURFACE);
    }
}
