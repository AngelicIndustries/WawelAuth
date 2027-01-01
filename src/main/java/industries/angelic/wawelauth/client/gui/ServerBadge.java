package industries.angelic.wawelauth.client.gui;

import industries.angelic.wawelauth.wawelclient.data.AccountStatus;

/** One row's castle, validity square and face, in scaled list coordinates. */
public final class ServerBadge {

    public static final int ICON_WIDTH = 16, ICON_HEIGHT = 17, HEAD = 12, STATUS = 8;
    public int x, y, headX, headY, statusX, statusY;

    public void layout(int left, int top, int width) {
        x = left + width - 34;
        y = top + 10;
        statusX = x - 2 - STATUS;
        statusY = y + (ICON_HEIGHT - STATUS) / 2;
        headX = statusX - 2 - HEAD;
        headY = y + (ICON_HEIGHT - HEAD) / 2;
    }

    public boolean castle(double mx, double my) {
        return mx >= x && mx < x + ICON_WIDTH && my >= y && my < y + ICON_HEIGHT;
    }

    public boolean status(double mx, double my) {
        return mx >= statusX && mx < statusX + STATUS && my >= statusY && my < statusY + STATUS;
    }

    public boolean head(double mx, double my) {
        return mx >= headX && mx < headX + HEAD && my >= headY && my < headY + HEAD;
    }

    public void statusSquare(GuiFill canvas, AccountStatus status) {
        canvas.fill(statusX, statusY, statusX + STATUS, statusY + STATUS, 0xFF000000);
        canvas
            .fill(statusX + 1, statusY + 1, statusX + STATUS - 1, statusY + STATUS - 1, StatusColors.getColor(status));
    }

    public void spinner(GuiFill canvas) {
        LoadingSpinner.draw(canvas, x + ICON_WIDTH - LoadingSpinner.SIZE, y + ICON_HEIGHT - LoadingSpinner.SIZE);
    }
}
