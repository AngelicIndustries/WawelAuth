package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.util.List;

import com.google.zxing.common.BitMatrix;

import industries.angelic.wawelauth.client.auth.LimboAuthSetup;
import industries.angelic.wawelauth.client.auth.LimboAuthSetup.Action;

/** Pause-menu actions for the current connection. Enrollment material belongs to this opening only. */
public final class PluginToolsPopup extends PluginPopup<PluginToolsPopup.Surface> {

    private static final String LIMBO = "wawelauth.gui.limbo.", LOGIN = "wawelauth.gui.plugin_login.";
    private static final String FACTOR = "wawelauth.gui.factor.";
    private static final int QR = 108, PER_PAGE = 16, CODE_ROW = 12;

    public interface Surface extends PluginPopup.Surface {

        void disconnect();
    }

    public enum Tool {

        AUTHME_LOGOUT("wawelauth.gui.authme.logout_prompt"),
        LIMBO_LOGOUT(LIMBO + "logout_title"),
        FACTOR(LIMBO + "factor_title");

        public final String title;

        Tool(String title) {
            this.title = title;
        }

        public boolean available(PluginSession session) {
            return this == AUTHME_LOGOUT ? session.prompts.canLogOut() : session.canManage();
        }
    }

    private enum Page {
        MENU,
        FORM,
        KEY,
        CODES,
        DONE
    }

    private final Tool tool;
    private final String address, name;
    private final LimboAuthSetup setup = new LimboAuthSetup();
    private final Field password, code;
    private Page page;
    private Action action;
    private boolean awaiting, disconnectAfterwards = true;
    private String status = "", copyLabel;
    private int offset, copyTicks, detailsX, textY;
    private BitMatrix qr;
    private List<String> note, feedback;

    public PluginToolsPopup(Surface surface, Tool tool, String address, String name, Runnable back) {
        super(tool.title, surface, tr(LOGIN + "destination", name, address), back);
        this.tool = tool;
        this.address = address;
        this.name = name;
        password = host.editor(COMMON + "password", 256, Kind.PASSWORD);
        code = host.editor(LOGIN + "code", 6, Kind.MASKED);
        page = tool == Tool.FACTOR ? Page.MENU : Page.FORM;
        if (page == Page.FORM) action = Action.LOGOUT;
    }

    private Field input() {
        return action == Action.ENABLE ? password : code;
    }

    @Override
    public boolean editing() {
        return !disposed && !awaiting && page == Page.FORM && action.requiresInput();
    }

    public boolean enrolling() {
        return awaiting && action == Action.ENABLE;
    }

    public boolean receive(String text) {
        return !disposed && awaiting && surface.current() && setup.receive(text, surface.now());
    }

    private String description() {
        switch (page) {
            case FORM:
                if (tool == Tool.AUTHME_LOGOUT) return "";
                if (action == Action.LOGOUT) return tr(LIMBO + "logout_prompt");
                return tr(LIMBO + (action == Action.ENABLE ? "enable" : "disable"));
            case KEY:
                return tr(LIMBO + (qr == null ? "manual" : "scan"));
            case CODES:
                return tr(LIMBO + "save");
            case DONE:
                return tr(LIMBO + setup.result());
            default:
                return "";
        }
    }

    @Override
    void layoutBody(int w) {
        int inset = page == Page.KEY && qr != null ? QR + FORM_GAP : 0;
        note = lines(description(), w - inset);
        feedback = lines(status, w);
        int body = block(note) + block(feedback);
        switch (page) {
            case MENU:
                body += STEP;
                break;
            case FORM:
                if (tool != Tool.AUTHME_LOGOUT) body += STEP;
                break;
            case KEY:
                body = Math.max(QR, body + 4 * LINE + FORM_GAP) + FORM_GAP;
                break;
            case CODES:
                body += PER_PAGE / 2 * CODE_ROW + FORM_GAP;
                break;
            default:
                break;
        }
        frame(w, HEADER + body + CONTROL_HEIGHT);
        detailsX = left + inset;
        textY = top + HEADER;
        int footer = bottom - CONTROL_HEIGHT;
        switch (page) {
            case MENU:
                actionAt(textY, 0, 2, LIMBO + "setup_label", Style.PRIMARY, () -> start(Action.ENABLE));
                actionAt(textY, 1, 2, LIMBO + "disable_label", Style.DANGER, () -> start(Action.DISABLE));
                actionAt(footer, 0, 1, "gui.done", Style.NORMAL, this::close);
                break;
            case FORM:
                if (action.requiresInput()) {
                    placeAt(input(), textY, inner);
                    textY += STEP;
                } else if (tool == Tool.LIMBO_LOGOUT) {
                    toggle(
                        textY + block(note),
                        inner,
                        tr(LIMBO + "disconnect"),
                        disconnectAfterwards,
                        this::toggleDisconnect);
                }
                String submit = action == Action.LOGOUT ? LOGIN + "logout"
                    : FACTOR + (action == Action.ENABLE ? "enable" : "disable");
                actionAt(footer, 0, 2, "gui.cancel", Style.NORMAL, awaiting ? null : this::close);
                actionAt(
                    footer,
                    1,
                    2,
                    submit,
                    action == Action.ENABLE ? Style.PRIMARY : Style.DANGER,
                    awaiting ? null : this::submit);
                break;
            case KEY:
            case CODES:
                String copy = copyTicks > 0 ? copyLabel : FACTOR + (page == Page.KEY ? "copy_key" : "copy_codes");
                String next = page == Page.KEY ? setup.recovery() == null ? "gui.done" : LIMBO + "codes"
                    : offset + PER_PAGE < setup.recovery().length ? LIMBO + "next" : FACTOR + "save";
                actionAt(footer, 0, 2, copy, Style.NORMAL, this::copy);
                actionAt(footer, 1, 2, next, Style.PRIMARY, this::advance);
                break;
            case DONE:
                actionAt(footer, 0, 1, "gui.done", Style.PRIMARY, this::close);
                break;
        }
    }

    @Override
    public void draw(Canvas canvas) {
        if (disposed) return;
        super.draw(canvas);
        drawLines(canvas, note, detailsX, textY, left + inner - detailsX, page == Page.FORM ? WARNING : TEXT_PRIMARY);
        drawLines(
            canvas,
            feedback,
            left,
            bottom - CONTROL_HEIGHT - block(feedback),
            inner,
            awaiting ? TEXT_SECONDARY : DANGER);
        if (page == Page.KEY) {
            AuthenticatorQr.drawQr(canvas, qr, left + QR / 2, textY + QR / 2, QR);
            String key = setup.key();
            int y = bottom - STEP - 4 * LINE;
            for (int i = 0; i < 4; i++) {
                int start = i * 8;
                String line = key.substring(start, start + 4) + " " + key.substring(start + 4, start + 8);
                canvas.text(line, detailsX, y + i * LINE, left + inner - detailsX, THEME_LIGHTER, false);
            }
        } else if (page == Page.CODES) {
            String[] codes = setup.recovery();
            for (int i = 0; i < PER_PAGE && offset + i < codes.length; i++) {
                int x = left + (i % 2) * (inner / 2), y = textY + block(note) + (i / 2) * CODE_ROW;
                String value = codes[offset + i];
                float scale = host.fit(value, inner / 2 - 2)
                    .equals(value) ? 1f : .8f;
                host.scaled(value, x, y, scale, THEME_LIGHTER);
            }
        }
    }

    private void toggleDisconnect() {
        if (disposed || awaiting || page != Page.FORM || tool != Tool.LIMBO_LOGOUT) return;
        disconnectAfterwards = !disconnectAfterwards;
        update();
    }

    private void start(Action next) {
        if (disposed || page != Page.MENU || !surface.current()) return;
        action = next;
        show(Page.FORM);
    }

    private void show(Page next) {
        password.clear();
        code.clear();
        page = next;
        status = "";
        copyTicks = 0;
        update();
    }

    @Override
    public void submit() {
        if (disposed || page != Page.FORM || awaiting || !surface.current()) return;
        String value = action.requiresInput() ? input().value() : "";
        String problem = action.error(value);
        if (problem != null) {
            status = tr(problem);
        } else {
            if (action.requiresInput()) input().clear();
            if (!surface.send(tool == Tool.AUTHME_LOGOUT ? "/logout" : action.message(value))) {
                status = tr(LOGIN + "refused");
            } else if (tool == Tool.AUTHME_LOGOUT) {
                super.close();
                return;
            } else {
                awaiting = true;
                setup.submitted(action, surface.now());
                status = tr(LOGIN + "waiting");
            }
        }
        update();
    }

    @Override
    public void tick() {
        if (disposed) return;
        if (!surface.current()) {
            super.close();
            return;
        }
        if (copyTicks > 0 && --copyTicks == 0) update();
        if (!awaiting) return;
        setup.expire(surface.now());
        if (setup.waiting()) return;
        awaiting = false;
        if (setup.key() != null) {
            try {
                BitMatrix matrix = AuthenticatorQr.forServer(address, name, setup.key());
                if (matrix.getWidth() <= QR) qr = matrix;
            } catch (Exception ignored) {
                // The manual key remains available. Never log the payload.
            }
            show(Page.KEY);
            return;
        }
        switch (setup.result()) {
            case "wrong_password":
            case "wrong_code":
            case "wait_retry":
                status = tr(LOGIN + setup.result());
                update();
                return;
            case "logged_out":
                if (disconnectAfterwards) {
                    dispose();
                    surface.disconnect();
                    return;
                }
                break;
            default:
                break;
        }
        show(Page.DONE);
    }

    private boolean enrollmentPage() {
        return page == Page.KEY || page == Page.CODES;
    }

    private void copy() {
        if (disposed || !enrollmentPage() || !surface.current()) return;
        String value = page == Page.KEY ? setup.key() : String.join("\n", setup.recovery());
        copyLabel = host.copy(value) ? COMMON + "copied" : FACTOR + "copy_failed";
        copyTicks = 40;
        update();
    }

    private void advance() {
        if (disposed || !enrollmentPage() || !surface.current()) return;
        if (page == Page.CODES) offset += PER_PAGE;
        if (setup.recovery() == null || offset >= setup.recovery().length) super.close();
        else show(Page.CODES);
    }

    @Override
    public void close() {
        if (disposed || awaiting || enrollmentPage()) return;
        if (page == Page.FORM && action != Action.LOGOUT) show(Page.MENU);
        else super.close();
    }

    @Override
    void detach() {
        password.clear();
        code.clear();
        setup.clear();
        qr = null;
    }
}
