package industries.angelic.wawelauth.client.gui;

/** The same floating back-mode control in the manager, texture editor and cape creator. */
final class PreviewButton {

    static final int SIZE = 22;
    private static final int INSET = 2;

    interface Surface extends GuiFill {

        void icon(String path, int x, int y, int width, int height, int tint);
    }

    private PreviewButton() {}

    static void draw(Surface surface, String image, int x, int y, boolean hover) {
        if (hover) surface.fill(x, y, x + SIZE, y + SIZE, 0x26FFFFFF);
        int size = SIZE - 2 * INSET;
        surface.icon(image, x + INSET, y + INSET, size, size, PopupPalette.TEXT_PRIMARY);
    }
}
