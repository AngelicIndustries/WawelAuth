package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Native editors retain the caret and selection. The form decides which ones are active and where they go. */
public abstract class FormPopup extends PopupView {

    public enum Kind {
        TEXT,
        PASSWORD,
        MASKED
    }

    public abstract static class Field {

        public int x, y, width;

        public abstract String value();

        public abstract void set(String value);

        public abstract void mask();

        public abstract boolean focused();

        final void clear() {
            mask();
            set("");
        }
    }

    public interface Host {

        Field editor(String hintKey, int limit, Kind kind);

        List<String> wrap(String text, int width);

        String fit(String text, int width);

        void scaled(String text, int x, float y, float scale, int color);

        default void small(String text, int x, float y) {
            scaled(text, x, y, .8f, TEXT_SECONDARY);
        }

        void pasteIcon(int x, int y, boolean hover);

        String clipboard();

        boolean copy(String text);
    }

    static final String COMMON = "wawelauth.gui.common.";
    static final int STEP = CONTROL_HEIGHT + FORM_GAP;

    static final int LINE = 11, MAX_LINES = 3;
    final Host host;
    private final Runnable cancel;
    private final List<Field> visible = new ArrayList<>();
    public final List<Field> fields = Collections.unmodifiableList(visible);
    private Field focus;
    private boolean initialized;
    boolean disposed;

    FormPopup(String key, Host host, Runnable cancel, Object... args) {
        super(key, args);
        this.host = host;
        this.cancel = cancel;
    }

    public abstract boolean editing();

    public abstract void submit();

    abstract void detach();

    public boolean confirming() {
        return false;
    }

    public void drawConfirmation(Canvas canvas) {}

    @Override
    public void close() {
        if (disposed) return;
        dispose();
        cancel.run();
    }

    public final void dispose() {
        if (disposed) return;
        disposed = true;
        detach();
    }

    final void update() {
        if (initialized && !disposed) refresh();
    }

    final void focus(Field field) {
        focus = field;
    }

    /** Called by the host once the current set of native widgets has been attached. */
    public final Field takeFocus() {
        if (!editing()) {
            for (Field field : fields) if (field.focused()) focus = field;
            return null;
        }
        Field next = focus;
        focus = null;
        if (fields.contains(next)) return next;
        for (Field field : fields) if (field.focused()) return field;
        return defaultFocus();
    }

    Field defaultFocus() {
        return fields.isEmpty() ? null : fields.get(0);
    }

    public void edited() {}

    public boolean cycleEditors() {
        return false;
    }

    public final void tab(boolean reverse) {
        if (!editing() || fields.isEmpty()) return;
        for (int i = 0; i < fields.size(); i++) if (fields.get(i)
            .focused()) {
                focus(fields.get(Math.floorMod(i + (reverse ? -1 : 1), fields.size())));
                return;
            }
        focus(fields.get(reverse ? fields.size() - 1 : 0));
    }

    @Override
    protected final void resize() {
        initialized = true;
    }

    final void resetFields() {
        visible.clear();
    }

    final void placeAt(Field field, int y, int w) {
        placeAt(field, left, y, w);
    }

    final void placeAt(Field field, int x, int y, int w) {
        field.x = x;
        field.y = y;
        field.width = w;
        visible.add(field);
    }

    final void actionAt(int y, int column, int count, String key, Style style, Runnable run) {
        int x = (inner + FORM_GAP) * column / count;
        int end = (inner + FORM_GAP) * (column + 1) / count - FORM_GAP;
        button(left + x, y, end - x, tr(key), run == null ? Style.DISABLED : style, run);
    }

}
