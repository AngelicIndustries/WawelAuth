package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

import industries.angelic.wawelauth.client.auth.AccountForm;
import industries.angelic.wawelauth.client.auth.AccountForm.Tone;

/** Account requests with a fixed feedback row and optional confirmation over the editable form. */
abstract class AccountFormPopup extends FormPopup implements AccountForm.View {

    private final BooleanSupplier current;
    private List<String> heading, feedback;
    private List<String> caption = Collections.emptyList(), instructions = Collections.emptyList();
    private String status = "";
    private Tone tone = Tone.PROGRESS;
    private int captionY, instructionsY, feedbackY;
    private String description;
    private int actionsY;
    private Confirmation confirmation;
    int bodyY;

    AccountFormPopup(String key, String provider, Host host, BooleanSupplier current, Runnable cancel) {
        super(key, host, cancel, ProviderDisplayName.displayName(provider));
        this.current = current;
    }

    AccountFormPopup(String key, Host host, Runnable cancel, Object... args) {
        super(key, host, cancel, args);
        current = () -> true;
    }

    final boolean check(String error) {
        if (!disposed && current.getAsBoolean()) return true;
        detach();
        message(error, Tone.ERROR);
        return false;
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

    /** Preserve the classic 14px heading and fixed feedback row. A short single-line error never moves the buttons. */
    final void form(String subtitle, String prompt, int rows) {
        form(subtitle, prompt, rows, 240, 1);
    }

    final void form(String subtitle, String prompt, int rows, int preferredWidth, int actionRows) {
        int w = Math.min(preferredWidth, width - 32);
        description = subtitle;
        caption = subtitle == null || subtitle.isEmpty() ? Collections.emptyList()
            : host.wrap(subtitle, (int) (w / .8f));
        instructions = prompt == null ? Collections.emptyList() : host.wrap(prompt, w);
        int sub = Math.min(2, caption.size()) * 10;
        if (sub > 0 && actionRows == 1) sub = Math.max(STEP, sub + FORM_GAP);
        int note = instructions.isEmpty() ? 0 : Math.max(rows == 0 ? 12 : STEP, instructions.size() * LINE + 2);
        int body = Math.max(0, rows * STEP - FORM_GAP);
        panelLayout(title, w, sub + note + body, actionRows, true);
        captionY = bodyY - (actionRows > 1 ? 7 : 0);
        instructionsY = bodyY + sub;
        bodyY = instructionsY + note;
    }

    /** Keep the classic title, feedback and button spacing for forms with custom content. */
    final void panelLayout(String headingText, int preferredWidth, int bodyHeight, int actionRows,
        boolean reserveStatus) {
        resetFields();
        confirmation = null;
        int w = Math.min(preferredWidth, width - 32);
        heading = host.wrap(headingText, w);
        feedback = status.isEmpty() ? Collections.emptyList() : host.wrap(status, w);
        int header = 14 + (heading.size() - 1) * LINE + FORM_GAP;
        int footer = !reserveStatus && feedback.isEmpty() ? FORM_GAP
            : 16 + Math.max(0, Math.min(feedback.size(), MAX_LINES) - 1) * LINE;
        frame(w, header + bodyHeight + footer + actionRows * STEP - FORM_GAP);
        bodyY = top + header;
        feedbackY = bodyY + bodyHeight + 4;
        actionsY = bodyY + bodyHeight + footer;
    }

    final void place(Field field, int row, int w) {
        placeAt(field, bodyY + row * STEP, w);
    }

    final void action(int column, int count, String key, Style style, Runnable run) {
        actionAt(actionsY, column, count, key, style, run);
    }

    /** Layout again on resize. The covered form keeps its fields and loses its input targets. */
    final void confirmation(String question, String warning, Runnable accept) {
        confirmation(question, warning, inner, accept);
    }

    final void confirmation(String question, String warning, int preferredWidth, Runnable accept) {
        confirmation = new Confirmation(question, warning, Math.min(inner, preferredWidth), accept);
    }

    @Override
    public final boolean confirming() {
        return confirmation != null;
    }

    @Override
    public final void drawConfirmation(Canvas canvas) {
        if (confirmation != null) confirmation.draw(canvas);
    }

    private final class Confirmation {

        private final List<Control> covered = detachControls();
        private final List<String> question, warning;
        private final int x, y, w, detailY, base;

        Confirmation(String title, String detail, int width, Runnable accept) {
            w = width;
            x = (AccountFormPopup.this.width - w) / 2;
            question = host.wrap(title, w);
            warning = host.wrap(detail, (int) (w / .8f));
            int header = 14 + (question.size() - 1) * LINE + FORM_GAP;
            int height = header + 8 + warning.size() * 10 + 16 + CONTROL_HEIGHT;
            y = (AccountFormPopup.this.height - height) / 2;
            detailY = y + header;
            base = y + height;
            int half = (w - FORM_GAP) / 2;
            button(x, base - CONTROL_HEIGHT, half, tr(COMMON + "cancel"), Style.NORMAL, AccountFormPopup.this::close);
            button(
                x + half + FORM_GAP,
                base - CONTROL_HEIGHT,
                w - half - FORM_GAP,
                tr(COMMON + "delete"),
                Style.DANGER,
                () -> { if (!disposed && confirmation == this) accept.run(); });
        }

        void draw(Canvas canvas) {
            for (Control control : covered) control.draw(canvas, false);
            canvas.fill(0, 0, width, height, 0x7E121212);
            panel(canvas, x - FORM_PADDING, y - FORM_PADDING, x + w + FORM_PADDING, base + FORM_PADDING);
            for (int i = 0; i < question.size(); i++)
                canvas.text(question.get(i), x, y + 3 + i * LINE, w, THEME_LIGHTER, false);
            for (int i = 0; i < warning.size(); i++) host.small(warning.get(i), x, detailY + 1.5f + i * 10);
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
        drawBody(canvas);
        int color = tone == Tone.ERROR ? DANGER : tone == Tone.SUCCESS ? 0xFF55FF55 : progressColor();
        for (int i = 0; i < Math.min(MAX_LINES, feedback.size()); i++) {
            String line = feedback.get(i);
            if (i == MAX_LINES - 1 && feedback.size() > MAX_LINES) line += "...";
            canvas.text(line, left, feedbackY + i * LINE, inner, color, false);
        }
    }

    void drawBody(Canvas canvas) {
        for (int i = 0; i < Math.min(2, caption.size()); i++)
            host.small(caption.get(i) + (i == 1 && caption.size() > 2 ? "..." : ""), left, captionY + 3 + i * 10);
        for (int i = 0; i < instructions.size(); i++)
            canvas.text(instructions.get(i), left, instructionsY + 2 + i * LINE, inner, TEXT_SECONDARY, false);
    }

    @Override
    public String tooltip(int x, int y) {
        if (confirming() || x < left || x >= left + inner) return null;
        if (caption.size() > 2 && y >= captionY && y < instructionsY) return description;
        if (feedback.size() > MAX_LINES && y >= feedbackY && y < feedbackY + MAX_LINES * LINE) return status;
        return null;
    }
}
