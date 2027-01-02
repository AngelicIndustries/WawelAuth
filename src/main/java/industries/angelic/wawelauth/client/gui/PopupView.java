package industries.angelic.wawelauth.client.gui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

import industries.angelic.wawelauth.wawelclient.platform.ClientPlatform;

/** A dialog owns its layout, painting and actions. Minecraft provides the font and native focus/input. */
public abstract class PopupView extends PopupPalette {

    public interface Typography {

        List<String> wrap(String text, int width);

        void scaled(String text, int x, float y, float scale, int color);
    }

    public interface Canvas extends GuiFill {

        void text(String label, int x, int y, int width, int color, boolean centered);

        int accent();
    }

    public enum Style {
        NORMAL,
        DISABLED,
        PRIMARY,
        SELECTED_TAB,
        DANGER,
        CHECKED,
        UNCHECKED
    }

    public static class Control {

        public final int x, y, width, height;
        public final String label;
        public final Style style;
        public final Runnable press;

        protected Control(int x, int y, int width, int height, String label, Style style, Runnable press) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.label = label;
            this.style = style;
            this.press = press;
        }

        public final boolean contains(int mx, int my) {
            return mx >= x && mx < x + width && my >= y && my < y + height;
        }

        public void draw(Canvas canvas, boolean hover) {
            if (style == Style.CHECKED || style == Style.UNCHECKED) {
                boolean checked = style == Style.CHECKED;
                canvas.fill(x, y, x + width, y + height, checked ? 0x78000000 : hover ? 0xE0000000 : 0x30000000);
                if (checked) canvas.fill(x + width - 3, y, x + width, y + height, canvas.accent());
                canvas.fill(x + 4, y + 3, x + 13, y + 12, TEXT_PRIMARY);
                canvas.fill(x + 5, y + 4, x + 12, y + 11, 0xFF1A1A1A);
                if (checked) canvas.fill(x + 6, y + 5, x + 11, y + 10, TEXT_PRIMARY);
                canvas.text(label, x + 18, y + 4, width - 20, checked ? THEME_LIGHTER : TEXT_SECONDARY, false);
                return;
            }
            boolean primary = style == Style.PRIMARY || style == Style.SELECTED_TAB;
            int fill = primary ? (hover ? SELECTED_HOVER : SELECTED) : (hover ? BUTTON_HOVER : BUTTON_IDLE);
            int text = hover ? TEXT_PRIMARY : (primary ? 0xFFE4F7F2 : TEXT_BUTTON_IDLE);
            if (style == Style.DANGER) text = hover ? 0xFFFFA6A6 : 0xFFFF8989;
            if (style == Style.DISABLED) {
                fill = BUTTON_DISABLED;
                text = TEXT_DISABLED;
            }
            canvas.fill(x, y, x + width, y + height, fill);
            if (style == Style.SELECTED_TAB) {
                canvas.fill(x, y + height - 1, x + width, y + height, canvas.accent());
                text = THEME_LIGHTER;
            }
            canvas.text(label, x + 4, y + (height - 8) / 2, width - 8, text, true);
        }
    }

    protected static final int TOGGLE_HEIGHT = 16;
    private final List<Control> items = new ArrayList<>();
    public final List<Control> controls = Collections.unmodifiableList(items);
    public final String title;
    protected int width, height, left, top, inner, bottom, mouseX, mouseY;

    public final void pointer(int x, int y) {
        mouseX = x;
        mouseY = y;
    }

    private Runnable bind;

    protected PopupView(String titleKey, Object... args) {
        title = ClientPlatform.tr(titleKey, args);
    }

    /** A caller can supply a fully formatted heading, including literal percent signs. */
    protected PopupView(Supplier<String> heading) {
        title = heading.get();
    }

    public final void init(int width, int height, Runnable bind) {
        boolean first = this.bind == null;
        this.width = width;
        this.height = height;
        this.bind = bind;
        resize();
        refresh();
        if (first) opened();
    }

    /** Start work only once, after the host has attached the initial widgets. */
    protected void opened() {}

    protected void resize() {}

    protected final void frame(int maxWidth, int contentHeight) {
        inner = Math.min(maxWidth, width - 2 * FORM_PADDING - 10);
        left = (width - inner) / 2;
        top = (height - contentHeight) / 2;
        bottom = top + contentHeight;
    }

    protected final void refresh() {
        items.clear();
        layout();
        bind.run();
    }

    protected abstract void layout();

    /** A confirmation paints these controls behind it without binding them to native input. */
    protected final List<Control> detachControls() {
        List<Control> previous = new ArrayList<>(items);
        items.clear();
        return previous;
    }

    protected final void add(Control control) {
        items.add(control);
    }

    protected final void button(int x, int y, int w, String label, Style style, Runnable press) {
        items.add(new Control(x, y, w, CONTROL_HEIGHT, label, style, press));
    }

    protected final void toggle(int y, int w, String label, boolean checked, Runnable press) {
        items.add(new Control(left, y, w, TOGGLE_HEIGHT, label, checked ? Style.CHECKED : Style.UNCHECKED, press));
    }

    protected final void panel(Canvas canvas, int x, int y, int right, int base) {
        canvas.fill(x, y, right, base, BORDER);
        canvas.fill(x + 1, y + 1, right - 1, base - 1, SURFACE);
    }

    public void draw(Canvas canvas) {
        panel(canvas, left - FORM_PADDING, top - FORM_PADDING, left + inner + FORM_PADDING, bottom + FORM_PADDING);
        canvas.text(title, left, top + 3, inner, THEME_LIGHTER, false);
    }

    public abstract void close();

    public void tick() {}

    public String tooltip(int x, int y) {
        return null;
    }

    public boolean scroll(int rows) {
        return false;
    }

    public boolean scrollbar(Scrollbar.Event event, int x, int y) {
        return false;
    }
}
