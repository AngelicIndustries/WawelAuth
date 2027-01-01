package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.client.gui.CapeColor.*;

import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import industries.angelic.wawelauth.wawelclient.platform.ClientPlatform;

/** Color changes are a draft until Done. The native editor owns the cursor and selection. */
public final class CapeColorPopup extends PopupView {

    public interface Surface extends Canvas {

        int textWidth(String value);

        default void gradient(CapeColor color, int row, int x, int y) {
            for (int i = 0; i < TRACK; i++) {
                fill(x + i, y, x + i + 1, y + 6, 0xFF000000 | color.trackColor(row, i / (float) (TRACK - 1)));
            }
        }
    }

    public static final int HEX_WIDTH = 94, HEX_HEIGHT = 14, HEX_LENGTH = 8;
    private static final int TRACK_X = 21, TRACK_Y = 47, STEP = 16;
    private final CapeColor color = new CapeColor();
    private final IntConsumer picked;
    private final Runnable back;
    private final Consumer<String> updateHex;
    private boolean valid = true;
    private int dragging = -1;

    public CapeColorPopup(int initial, IntConsumer picked, Runnable back, Consumer<String> updateHex) {
        super(CapeEditor.KEY + "color");
        this.picked = picked;
        this.back = back;
        this.updateHex = updateHex;
        color.setRgb(initial);
    }

    @Override
    protected void resize() {
        left = (width - WIDTH) / 2;
        top = (height - HEIGHT) / 2;
        dragging = -1;
    }

    @Override
    protected void layout() {
        tab(99, "HSV", false);
        tab(135, "RGB", true);
        add(new Control(left + 7, top + 101, 64, 16, ClientPlatform.tr("gui.cancel"), Style.NORMAL, this::close));
        add(
            new Control(
                left + 105,
                top + 101,
                64,
                16,
                ClientPlatform.tr("gui.done"),
                valid ? Style.PRIMARY : Style.DISABLED,
                this::submit));
    }

    private void tab(int x, String label, boolean rgb) {
        add(
            new Control(
                left + x,
                top + 7,
                34,
                14,
                label,
                color.channels == rgb ? Style.SELECTED_TAB : Style.NORMAL,
                () -> {
                    color.channels = rgb;
                    refresh();
                }));
    }

    @Override
    public void close() {
        back.run();
    }

    public void submit() {
        if (!valid) return;
        picked.accept(color.rgb);
        close();
    }

    public int hexX() {
        return left + 35;
    }

    public int hexY() {
        return top + 30;
    }

    public boolean hexHit(int x, int y) {
        return x >= left + 31 && x < left + 133 && y >= top + 27 && y < top + 41;
    }

    public String formatted() {
        return String.format(Locale.ROOT, "#%06X", color.rgb);
    }

    public void edited(String raw) {
        Integer parsed = parseHex(raw);
        // A slider write can round-trip through the editor. Keep the precise HSV fractions.
        if (parsed != null && parsed != color.rgb) color.setRgb(parsed);
        setValid(parsed != null);
    }

    private void setValid(boolean next) {
        if (valid == next) return;
        valid = next;
        refresh();
    }

    @Override
    public boolean scrollbar(Scrollbar.Event event, int x, int y) {
        if (event == Scrollbar.Event.PRESS) {
            int offset = y - top - TRACK_Y;
            dragging = x >= left + TRACK_X && x < left + TRACK_X + TRACK
                && offset >= 0
                && offset < STEP * 3
                && offset % STEP < 12 ? offset / STEP : -1;
        }
        if (dragging < 0) return false;
        if (event == Scrollbar.Event.RELEASE) dragging = -1;
        else {
            color.slide(dragging, x - left - TRACK_X - 2);
            updateHex.accept(formatted());
            setValid(true);
        }
        return true;
    }

    @Override
    public void draw(Canvas canvas) {
        panel(canvas, left, top, left + WIDTH, top + HEIGHT);
        canvas.text(title, left + 7, top + 10, 88, THEME_LIGHTER, false);
        canvas.text("Hex", left + 7, top + 30, 24, TEXT_SECONDARY, false);
        canvas.fill(left + 31, top + 27, left + 133, top + 41, FIELD);
        canvas.fill(left + 31, top + 40, left + 133, top + 41, valid ? canvas.accent() : DANGER);
        canvas.fill(left + 139, top + 27, left + 169, top + 41, 0xFF000000 | color.rgb);
        for (int row = 0; row < 3; row++) drawSlider((Surface) canvas, row);
    }

    private void drawSlider(Surface c, int row) {
        int start = left + TRACK_X, y = top + TRACK_Y + row * STEP;
        float f = color.fraction(row);
        String label = (color.channels ? "RGB" : "HSV").substring(row, row + 1);
        String number = String.valueOf(Math.round(f * (color.channels ? 255 : row == 0 ? 360 : 100)));
        int w = c.textWidth(number);
        c.text(label, left + 7, y + 2, 14, TEXT_SECONDARY, false);
        c.text(number, left + 169 - w, y + 2, w, TEXT_SECONDARY, false);
        c.gradient(color, row, start, y + 3);
        int knob = start + Math.round(f * (TRACK - 4));
        c.fill(knob, y, knob + 4, y + 12, 0xFF000000);
        c.fill(knob + 1, y + 1, knob + 3, y + 11, TEXT_PRIMARY);
    }
}
