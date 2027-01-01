package industries.angelic.wawelauth.client.gui;

/** Scaled GUI pixels. Reserve the actions first, then size the list to its contents. */
final class StandalonePickerLayout {

    static final int ROW = 16;
    static final int EDIT = 16;
    static final int PAD = 6;
    static final int SCROLLBAR = Scrollbar.WIDTH;
    private static final int LIST_MARGIN = 4;
    private static final int MAX_ROWS = 8;

    final int left;
    final int width;
    final int header;
    final int top;
    final int rows;
    final int area;
    final int listWidth;
    final int actions;
    final int stride;
    final int panelHeight;

    StandalonePickerLayout(int screenWidth, int screenHeight, int size, boolean subtitle, boolean status,
        int actionRows, int buttonHeight) {
        width = Math.min(200, screenWidth - 10) - 2 * PAD;
        left = (screenWidth - width) / 2;
        int heading = 12 + (subtitle ? 10 : 0) + LIST_MARGIN;
        int footer = LIST_MARGIN + (status ? 14 : 0);
        int available = screenHeight - 10 - 2 * PAD - heading - footer;
        stride = buttonHeight
            + Math.min(3, Math.max(1, (available - ROW - actionRows * buttonHeight) / Math.max(1, actionRows - 1)));
        int controls = (actionRows - 1) * stride + buttonHeight;
        rows = Math.max(1, Math.min(Math.min(MAX_ROWS, size), (available - controls) / ROW));
        area = rows * ROW;
        listWidth = width - (size > rows ? SCROLLBAR : 0);
        panelHeight = 2 * PAD + heading + area + footer + controls;
        header = (screenHeight - panelHeight) / 2 + PAD;
        top = header + heading;
        actions = top + area + footer;
    }

    boolean contains(int x, int y) {
        return x >= left && x < left + listWidth && y >= top && y < top + area;
    }
}
