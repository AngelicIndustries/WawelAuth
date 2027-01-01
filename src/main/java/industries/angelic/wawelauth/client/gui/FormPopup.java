package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

import industries.angelic.wawelauth.client.auth.AccountForm;
import industries.angelic.wawelauth.client.auth.AccountForm.Tone;

/** Native editors retain the caret and selection. The form decides which ones are active and where they go. */
public abstract class FormPopup extends PopupView implements AccountForm.View {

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

        void small(String text, int x, float y);

        void pasteIcon(int x, int y, boolean hover);

        String clipboard();

        void copy(String text);
    }

    static final String COMMON = "wawelauth.gui.common.";
    static final int STEP = CONTROL_HEIGHT + FORM_GAP;
    private static final int LINE = 11, MAX_LINES = 3;
    final Host host;
    private final BooleanSupplier current;
    private final Runnable cancel;
    private final List<Field> visible = new ArrayList<>();
    public final List<Field> fields = Collections.unmodifiableList(visible);
    private Field focus;
    private boolean initialized, disposed;
    private List<String> heading, caption, instructions, feedback;
    private String status = "";
    private Tone tone = Tone.PROGRESS;
    private int captionY, instructionsY, feedbackY;
    private String description;
    private int actionsY;
    private Confirmation confirmation;
    int bodyY;

    FormPopup(String key, String provider, Host host, BooleanSupplier current, Runnable cancel) {
        super(key, ProviderDisplayName.displayName(provider));
        this.host = host;
        this.current = current;
        this.cancel = cancel;
    }

    public abstract boolean editing();

    public abstract void submit();

    abstract void clearSecrets();

    abstract AccountForm<?, ?> flow();

    final boolean check(String error) {
        if (!disposed && current.getAsBoolean()) return true;
        flow().close();
        clearSecrets();
        message(error, Tone.ERROR);
        return false;
    }

    @Override
    public void close() {
        if (disposed) return;
        dispose();
        cancel.run();
    }

    public final void dispose() {
        if (disposed) return;
        disposed = true;
        flow().close();
        clearSecrets();
    }

    @Override
    public final void message(String key, Tone tone) {
        text(tr(key), tone);
    }

    @Override
    public void text(String text, Tone tone) {
        this.status = text == null ? "" : text;
        this.tone = tone;
        update();
    }

    @Override
    public void deviceCode(String code) {}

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
        return fields.isEmpty() ? null : fields.get(0);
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

    /** Preserve the classic 14px heading and fixed feedback row. A short single-line error never moves the buttons. */
    final void form(String subtitle, String prompt, int rows) {
        form(subtitle, prompt, rows, 240, 1);
    }

    final void form(String subtitle, String prompt, int rows, int preferredWidth, int actionRows) {
        visible.clear();
        confirmation = null;
        int w = Math.min(preferredWidth, width - 32);
        heading = host.wrap(title, w);
        description = subtitle;
        caption = subtitle == null || subtitle.isEmpty() ? Collections.emptyList()
            : host.wrap(subtitle, (int) (w / .8f));
        instructions = prompt == null ? Collections.emptyList() : host.wrap(prompt, w);
        feedback = status.isEmpty() ? Collections.emptyList() : host.wrap(status, w);
        int header = 14 + (heading.size() - 1) * LINE + FORM_GAP;
        int sub = Math.min(2, caption.size()) * 10;
        if (sub > 0 && actionRows == 1) sub = Math.max(STEP, sub + FORM_GAP);
        int note = instructions.isEmpty() ? 0 : Math.max(rows == 0 ? 12 : STEP, instructions.size() * LINE + 2);
        int body = Math.max(0, rows * STEP - FORM_GAP);
        int footer = 16 + Math.max(0, Math.min(feedback.size(), MAX_LINES) - 1) * LINE;
        frame(w, header + sub + note + body + footer + actionRows * STEP - FORM_GAP);
        captionY = top + header - (actionRows > 1 ? 7 : 0);
        instructionsY = top + header + sub;
        bodyY = instructionsY + note;
        feedbackY = bodyY + body + 4;
        actionsY = feedbackY - 4 + footer;
    }

    final void place(Field field, int row, int w) {
        field.x = left;
        field.y = bodyY + row * STEP;
        field.width = w;
        visible.add(field);
    }

    final void action(int column, int count, String key, Style style, Runnable run) {
        actionAt(actionsY, column, count, key, style, run);
    }

    final void actionAt(int y, int column, int count, String key, Style style, Runnable run) {
        int x = (inner + FORM_GAP) * column / count;
        int end = (inner + FORM_GAP) * (column + 1) / count - FORM_GAP;
        button(left + x, y, end - x, tr(key), run == null ? Style.DISABLED : style, run);
    }

    /** Layout again on resize. The covered form keeps its fields and loses its input targets. */
    final void confirmation(String question, String warning, Runnable accept) {
        confirmation = new Confirmation(question, warning, accept);
    }

    public final boolean confirming() {
        return confirmation != null;
    }

    public final void drawConfirmation(Canvas canvas) {
        if (confirmation != null) confirmation.draw(canvas);
    }

    private final class Confirmation {

        private final List<Control> covered = detachControls();
        private final List<String> question, warning;
        private final int y, detailY, base;

        Confirmation(String title, String detail, Runnable accept) {
            question = host.wrap(title, inner);
            warning = host.wrap(detail, (int) (inner / .8f));
            int header = 14 + (question.size() - 1) * LINE + FORM_GAP;
            int height = header + 8 + warning.size() * 10 + 16 + CONTROL_HEIGHT;
            y = (FormPopup.this.height - height) / 2;
            detailY = y + header;
            base = y + height;
            actionAt(base - CONTROL_HEIGHT, 0, 2, COMMON + "cancel", Style.NORMAL, FormPopup.this::close);
            actionAt(
                base - CONTROL_HEIGHT,
                1,
                2,
                COMMON + "delete",
                Style.DANGER,
                () -> { if (confirmation == this) accept.run(); });
        }

        void draw(Canvas canvas) {
            for (Control control : covered) control.draw(canvas, false);
            canvas.fill(0, 0, width, height, 0x7E121212);
            panel(canvas, left - FORM_PADDING, y - FORM_PADDING, left + inner + FORM_PADDING, base + FORM_PADDING);
            for (int i = 0; i < question.size(); i++)
                canvas.text(question.get(i), left, y + 3 + i * LINE, inner, THEME_LIGHTER, false);
            for (int i = 0; i < warning.size(); i++) host.small(warning.get(i), left, detailY + 1.5f + i * 10);
        }
    }

    int progressColor() {
        return TEXT_SECONDARY;
    }

    @Override
    public final void draw(Canvas canvas) {
        panel(canvas, left - FORM_PADDING, top - FORM_PADDING, left + inner + FORM_PADDING, bottom + FORM_PADDING);
        for (int i = 0; i < heading.size(); i++)
            canvas.text(heading.get(i), left, top + 3 + i * LINE, inner, THEME_LIGHTER, false);
        for (int i = 0; i < Math.min(2, caption.size()); i++)
            host.small(caption.get(i) + (i == 1 && caption.size() > 2 ? "..." : ""), left, captionY + 3 + i * 10);
        for (int i = 0; i < instructions.size(); i++)
            canvas.text(instructions.get(i), left, instructionsY + 2 + i * LINE, inner, TEXT_SECONDARY, false);
        int color = tone == Tone.ERROR ? DANGER : tone == Tone.SUCCESS ? 0xFF55FF55 : progressColor();
        for (int i = 0; i < Math.min(MAX_LINES, feedback.size()); i++) {
            String line = feedback.get(i);
            if (i == MAX_LINES - 1 && feedback.size() > MAX_LINES) line += "...";
            canvas.text(line, left, feedbackY + i * LINE, inner, color, false);
        }
    }

    @Override
    public String tooltip(int x, int y) {
        if (confirming() || x < left || x >= left + inner) return null;
        if (caption.size() > 2 && y >= captionY && y < instructionsY) return description;
        if (feedback.size() > MAX_LINES && y >= feedbackY && y < feedbackY + MAX_LINES * LINE) return status;
        return null;
    }
}
