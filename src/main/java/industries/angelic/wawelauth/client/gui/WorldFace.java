package industries.angelic.wawelauth.client.gui;

/** The new-world face follows the name field. Game adapters supply its actual bounds. */
public final class WorldFace {

    public static final int SIZE = 16;

    private WorldFace() {}

    public static int left(int fieldRight) {
        return fieldRight + 7;
    }

    public static int top(int fieldTop, int height) {
        return fieldTop + (height - SIZE) / 2;
    }

    public static void highlight(GuiFill canvas, int x, int y, int size, boolean dropping) {
        if (dropping) canvas.fill(x, y, x + size, y + size, 0x55FF0000);
        int left = x - 1, top = y - 1, right = x + size + 1, bottom = y + size + 1;
        canvas.fill(left, top, right, top + 1, PopupPalette.TEXT_PRIMARY);
        canvas.fill(left, bottom - 1, right, bottom, PopupPalette.TEXT_PRIMARY);
        canvas.fill(left, top + 1, left + 1, bottom - 1, PopupPalette.TEXT_PRIMARY);
        canvas.fill(right - 1, top + 1, right, bottom - 1, PopupPalette.TEXT_PRIMARY);
    }
}
