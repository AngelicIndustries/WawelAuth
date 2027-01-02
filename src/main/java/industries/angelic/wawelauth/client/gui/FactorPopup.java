package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.util.Collections;
import java.util.List;

import industries.angelic.wawelauth.client.gui.FactorFlow.Stage;

/** One opening of two-step settings, including resize and the one-time recovery screen. */
public final class FactorPopup extends FormPopup {

    private static final String KEY = "wawelauth.gui.factor.";
    private static final int SECTION = FORM_GAP + 2;
    private final FactorFlow flow;
    private final String subject;
    private final Field password, verification, proof;
    private List<String> heading, explanation, feedback;
    private int captionY, contentY, feedbackY, qrSize;
    private boolean clippedSubject, canSubmit;
    private int copyTicks;
    private String copyLabel;

    public FactorPopup(Host host, String profile, FactorFlow flow, Runnable back) {
        super(KEY + "title", host, back);
        this.flow = flow;
        subject = profile + " @ " + flow.issuer();
        password = host.editor("wawelauth.gui.credentials.current_password", 256, Kind.PASSWORD);
        verification = host.editor("wawelauth.gui.plugin_login.code", 6, Kind.PASSWORD);
        proof = host.editor(KEY + "code", 22, Kind.PASSWORD);
        flow.open();
    }

    @Override
    public boolean editing() {
        return !disposed && !flow.busy() && (flow.usesPassword() || flow.usesCode());
    }

    private Field code() {
        return flow.stage() == Stage.VERIFY ? verification : proof;
    }

    private boolean ready() {
        return flow.canSubmit(password.value(), code().value());
    }

    @Override
    protected void layout() {
        resetFields();
        Stage stage = flow.stage();
        int w = Math.min(240, width - 32);
        heading = host.wrap(title, w);
        clippedSubject = host.wrap(subject, w)
            .size() > 1;
        if (stage == Stage.CHECK) explanation = Collections.emptyList();
        else if (stage == Stage.MANAGE) explanation = host.wrap(tr(KEY + stage.explanation, flow.remaining()), w);
        else if (stage == Stage.REPLACE && !flow.usesCode()) explanation = host.wrap(tr(KEY + "recovered"), w);
        else explanation = host.wrap(tr(KEY + stage.explanation), w);
        String status = flow.busy() ? tr(KEY + "wait") : flow.error();
        feedback = status.isEmpty() ? Collections.emptyList() : host.wrap(status, w);
        int header = heading.size() * LINE + LINE + 2;
        int body = explanation.size() * LINE + flow.fieldHeight();
        int footer = SECTION + CONTROL_HEIGHT;
        if (!feedback.isEmpty()) footer += FORM_GAP + Math.min(MAX_LINES, feedback.size()) * LINE;
        int base = header + (body == 0 ? 0 : SECTION + body);
        qrSize = flow.qrSize(height - 2 * FORM_PADDING - base - footer - FORM_GAP);
        if (qrSize > 0) base += qrSize + FORM_GAP;
        frame(w, base + footer);
        captionY = top + header - LINE;
        contentY = top + header + SECTION + explanation.size() * LINE + FORM_GAP;
        feedbackY = top + base + FORM_GAP;

        int y = bottom - CONTROL_HEIGHT;
        canSubmit = ready();
        if (stage == Stage.MANAGE) {
            actionAt(contentY, 0, 1, KEY + "replace", Style.PRIMARY, () -> choose(Stage.REPLACE));
            actionAt(contentY + STEP, 0, 1, KEY + "regenerate", Style.NORMAL, () -> choose(Stage.REGENERATE));
            actionAt(y, 0, 2, COMMON + "close", Style.NORMAL, this::close);
            actionAt(y, 1, 2, KEY + "disable", Style.DANGER, () -> choose(Stage.ON));
            return;
        }
        if (stage == Stage.RECOVERY) {
            copyButton(y, 0, "copy_codes");
            actionAt(y, 1, 2, KEY + "save", Style.PRIMARY, this::acknowledge);
            return;
        }
        boolean input = flow.usesPassword() || flow.usesCode();
        actionAt(y, 0, input ? 2 : 1, COMMON + "close", Style.NORMAL, flow.canClose() ? this::close : null);
        if (!input) return;
        if (flow.usesPassword()) placeAt(password, contentY, inner);
        if (flow.usesPassword() && flow.usesCode()) placeAt(proof, contentY + STEP, inner);
        if (stage == Stage.VERIFY) {
            int row = keyY() + LINE + FORM_GAP;
            placeAt(verification, row, (inner - FORM_GAP) / 2);
            copyButton(row, 1, "copy_key");
        }
        actionAt(
            y,
            1,
            2,
            KEY + stage.action,
            stage == Stage.ON ? Style.DANGER : Style.PRIMARY,
            canSubmit ? this::submit : null);
    }

    private void choose(Stage action) {
        flow.choose(action);
        focus(password);
        update();
    }

    private int keyY() {
        return qrSize == 0 ? contentY : contentY + qrSize + FORM_GAP;
    }

    private void copyButton(int y, int column, String label) {
        actionAt(y, column, 2, copyTicks > 0 ? copyLabel : KEY + label, Style.NORMAL, flow.busy() ? null : this::copy);
    }

    private void copy() {
        String value = flow.copyValue();
        if (value == null) return;
        copyLabel = host.copy(value) ? COMMON + "copied" : KEY + "copy_failed";
        copyTicks = 40;
        if (flow.stage() == Stage.VERIFY) focus(verification);
        update();
    }

    @Override
    public void tick() {
        if (disposed) return;
        if (flow.tick()) {
            copyTicks = 0;
            focus(flow.usesPassword() ? password : verification);
            update();
        } else if ((copyTicks > 0 && --copyTicks == 0) || ready() != canSubmit) {
            for (Field field : fields) if (field.focused()) focus(field);
            update();
        }
    }

    @Override
    public void submit() {
        if (!editing()) return;
        if (!ready()) {
            if (flow.usesPassword() && flow.usesCode()
                && !password.value()
                    .isEmpty()) {
                focus(proof);
                update();
            }
            return;
        }
        flow.submit(password.value(), code().value());
        clearFields();
        copyTicks = 0;
        update();
    }

    private void clearFields() {
        password.clear();
        verification.clear();
        proof.clear();
    }

    private void acknowledge() {
        if (flow.stage() == Stage.RECOVERY) super.close();
    }

    @Override
    public void close() {
        if (flow.canClose()) super.close();
    }

    @Override
    void detach() {
        clearFields();
        flow.close();
    }

    @Override
    public void draw(Canvas canvas) {
        panel(canvas, left - FORM_PADDING, top - FORM_PADDING, left + inner + FORM_PADDING, bottom + FORM_PADDING);
        for (int i = 0; i < heading.size(); i++)
            canvas.text(heading.get(i), left, top + i * LINE, inner, THEME_LIGHTER, false);
        canvas.text(subject, left, captionY, inner, TEXT_SECONDARY, false);
        int y = captionY + LINE + SECTION;
        for (String line : explanation) {
            canvas.text(line, left, y, inner, TEXT_PRIMARY, false);
            y += LINE;
        }
        if (flow.stage() == Stage.VERIFY) {
            if (qrSize > 0) flow.drawQr(canvas, width / 2, contentY + qrSize / 2, qrSize);
            canvas.text(flow.key(), left, keyY(), inner, TEXT_PRIMARY, true);
        }
        for (int i = 0; i < flow.codeCount(); i++)
            canvas.text(flow.recoveryCode(i), left, contentY + i * FactorFlow.CODE_ROW, inner, TEXT_PRIMARY, true);
        for (int i = 0; i < Math.min(MAX_LINES, feedback.size()); i++) {
            String line = feedback.get(i);
            if (i == MAX_LINES - 1 && feedback.size() > MAX_LINES) line += "...";
            canvas.text(line, left, feedbackY + i * LINE, inner, flow.busy() ? TEXT_SECONDARY : DANGER, false);
        }
    }

    @Override
    public String tooltip(int x, int y) {
        if (x < left || x >= left + inner) return null;
        if (clippedSubject && y >= captionY && y < captionY + LINE) return subject;
        if (feedback.size() > MAX_LINES && y >= feedbackY && y < feedbackY + MAX_LINES * LINE) return flow.error();
        return null;
    }
}
