package industries.angelic.wawelauth.client.gui;

import java.util.function.IntConsumer;

/** One track per list. Offsets can count rows or pixels, as long as visible and total use the same unit. */
public final class Scrollbar {

    public static final int WIDTH = 7;

    public enum Event {
        PRESS,
        DRAG,
        RELEASE
    }

    private int x, y, height, length, maximum;
    private int grab = -1;

    public void layout(int left, int top, int height, int visible, int total) {
        x = left;
        y = top;
        this.height = height;
        maximum = Math.max(0, total - visible);
        length = maximum == 0 ? height : Math.min(height - 1, Math.max(5, height * visible / total));
        grab = -1;
    }

    private int top(int offset) {
        return y + Math.round((height - length) * (float) offset / maximum);
    }

    public void draw(GuiFill draw, int offset) {
        if (maximum == 0) return;
        int start = top(offset);
        draw.fill(x, y, x + WIDTH, y + height, 0x96323232);
        draw.fill(x, start, x + WIDTH, start + length, 0x96646464);
    }

    public boolean handle(Event event, int mx, int my, int offset, IntConsumer change) {
        if (event == Event.PRESS) {
            grab = -1;
            if (maximum == 0 || mx < x || mx >= x + WIDTH || my < y || my >= y + height) return false;
            int dy = my - top(offset);
            if (dy >= 0 && dy < length) {
                grab = dy;
                return true;
            }
            grab = length / 2;
        } else if (grab < 0) return false;

        int travel = height - length;
        int pos = Math.max(0, Math.min(my - y - grab, travel));
        if (event == Event.RELEASE) grab = -1;
        if (y + pos != top(offset)) {
            int next = Math.round(pos * (float) maximum / travel);
            if (next != offset) change.accept(next);
        }
        return true;
    }
}
