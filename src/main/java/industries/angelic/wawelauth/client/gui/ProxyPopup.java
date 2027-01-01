package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.client.gui.ProxyEditorTarget.MANAGER;
import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import industries.angelic.wawelauth.wawelclient.data.ProviderProxyType;
import industries.angelic.wawelauth.wawelclient.http.ProviderProxySupport;

/** Provider and game routes share an editor. The target owns the destination, test and storage. */
public final class ProxyPopup extends FormPopup {

    public static final String TITLE = MANAGER + "proxy_settings";
    private static final int PORT_WIDTH = 64;
    private final ProxyEditorTarget target;
    private final ProxyForm form;
    private final Field address, port, username, password;
    private ProxyEditor last;
    private boolean enabled;
    private ProviderProxyType type;
    private int statuses;

    public ProxyPopup(Host host, ProxyEditorTarget target, String unavailable, Runnable back) {
        super(target == null ? unavailable : TITLE, host, back);
        this.target = target;
        if (target == null) {
            form = null;
            address = port = username = password = null;
            return;
        }
        form = new ProxyForm(target);
        address = host.editor(MANAGER + "proxy_address", 255, Kind.TEXT);
        port = host.editor(MANAGER + "proxy_port", 5, Kind.TEXT);
        username = host.editor(MANAGER + "proxy_username", 128, Kind.TEXT);
        password = host.editor(MANAGER + "proxy_password", 256, Kind.PASSWORD);
        restore();
    }

    @Override
    public boolean editing() {
        return !disposed && form != null;
    }

    @Override
    protected void layout() {
        resetFields();
        if (target == null) {
            frame(210, 14 + STEP);
            actionAt(bottom - CONTROL_HEIGHT, 0, 1, COMMON + "close", Style.NORMAL, this::close);
            return;
        }
        int header = 14 + target.subjectLines.length * 10 + FORM_GAP;
        int body = 4 * STEP + (target.provider ? 10 : 0);
        frame(282, header + body + 27 + STEP);
        int y = top + header;
        actionAt(y, 0, 2, MANAGER + (enabled ? "proxy_enabled" : "proxy_disabled"), Style.NORMAL, this::toggleEnabled);
        actionAt(
            y,
            1,
            2,
            MANAGER + (type == ProviderProxyType.HTTP ? "proxy_type_http" : "proxy_type_socks"),
            Style.NORMAL,
            this::toggleType);
        placeAt(address, y + STEP, inner - FORM_GAP - PORT_WIDTH);
        placeAt(port, left + inner - PORT_WIDTH, y + STEP, PORT_WIDTH);
        placeAt(username, y + 2 * STEP, inner);
        placeAt(password, y + 3 * STEP, inner);
        statuses = y + body;
        int footer = bottom - CONTROL_HEIGHT;
        boolean dirty = form.dirty(draft());
        boolean busy = form.busy();
        actionAt(
            footer,
            0,
            4,
            busy ? COMMON + "working" : MANAGER + "proxy_test",
            Style.NORMAL,
            busy ? null : this::test);
        actionAt(footer, 1, 4, MANAGER + "apply", Style.PRIMARY, dirty && !busy ? this::apply : null);
        actionAt(footer, 2, 4, COMMON + "reset", Style.NORMAL, dirty && !busy ? this::restore : null);
        actionAt(footer, 3, 4, "gui.done", Style.PRIMARY, dirty ? null : this::done);
    }

    private ProxyEditor draft() {
        return new ProxyEditor(enabled, type, address.value(), port.value(), username.value(), password.value());
    }

    private void restore() {
        if (!editing() || form.busy()) return;
        last = form.saved();
        enabled = last.enabled;
        type = last.type;
        address.set(last.host);
        port.set(last.port);
        username.set(last.username);
        password.mask();
        password.set(last.password);
        form.changed();
        update();
    }

    private void toggleEnabled() {
        if (!editing()) return;
        enabled = !enabled;
        changed();
    }

    private void toggleType() {
        if (!editing()) return;
        type = type == ProviderProxyType.HTTP ? ProviderProxyType.SOCKS : ProviderProxyType.HTTP;
        changed();
    }

    private void changed() {
        last = draft();
        form.changed();
        update();
    }

    @Override
    public void tick() {
        if (!editing()) return;
        ProxyEditor current = draft();
        boolean refresh = form.dirty(last) != form.dirty(current);
        if (current.differsFrom(last)) {
            last = current;
            form.changed();
        }
        if (form.tick() || refresh) update();
    }

    private void test() {
        if (!editing() || form.busy()) return;
        last = draft();
        form.test(last);
        update();
    }

    private void apply() {
        if (!editing() || form.busy()) return;
        last = draft();
        if (!form.dirty(last)) return;
        if (form.apply(last)) restore();
        else update();
    }

    private void done() {
        if (editing() && !form.dirty(draft())) close();
    }

    @Override
    public void submit() {
        if (!editing()) return;
        if (form.dirty(draft())) apply();
        else close();
    }

    @Override
    void detach() {
        last = null;
        if (password != null) password.clear();
    }

    private boolean warning() {
        return target.provider && type == ProviderProxyType.HTTP
            && !ProviderProxySupport.isModernHttpProxyAuthAvailable()
            && (!username.value()
                .isEmpty()
                || !password.value()
                    .isEmpty());
    }

    @Override
    public void draw(Canvas canvas) {
        super.draw(canvas);
        if (target == null) return;
        float y = top + 15.5f;
        for (String subject : target.subjectLines) {
            host.small(host.fit(subject, (int) (inner / .8f)), left, y);
            y += 10;
        }
        if (warning())
            canvas.text(tr(MANAGER + "proxy_java8_basic_auth_unsupported"), left, statuses - 12, inner, DANGER, false);
        canvas.text(form.status(false), left, statuses + 2, inner, form.color(false), false);
        canvas.text(form.status(true), left, statuses + 17, inner, form.color(true), false);
    }

    @Override
    public String tooltip(int x, int y) {
        if (x < left || x >= left + inner) return null;
        if (y >= top + 3 && y < top + 13) return clipped(title, inner);
        if (target == null) return null;
        int line = y - top - 16;
        if (line >= 0 && line / 10 < target.subjectLines.length)
            return clipped(target.subjectLines[line / 10], (int) (inner / .8f));
        if (y >= statuses - 12 && y < statuses - 2 && warning())
            return clipped(tr(MANAGER + "proxy_java8_basic_auth_unsupported"), inner);
        if (y >= statuses + 2 && y < statuses + 12) return clipped(form.status(false), inner);
        if (y >= statuses + 17 && y < statuses + 27) return clipped(form.status(true), inner);
        return null;
    }

    private String clipped(String text, int width) {
        return text.equals(host.fit(text, width)) ? null : text;
    }
}
