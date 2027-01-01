package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.auth.LoginFlow;
import industries.angelic.wawelauth.wawelclient.LoginMethod;

/** Password, offline and browser sign-in, including a provider's follow-up prompt. */
public final class LoginPopup extends AccountFormPopup implements LoginFlow.View {

    private static final String KEY = "wawelauth.gui.login.";
    private static final int COPY_WIDTH = 74;
    private final LoginFlow flow;
    private final Field username, password, answer;
    private final String subtitle;
    private LoginFlow.Input input;
    private String prompt, code;
    private String copyLabel;
    private int copyTicks;

    public LoginPopup(Host host, String provider, String root, String initial, boolean registered,
        LoginFlow.Service service, Executor ui, BooleanSupplier current, Consumer<Long> result) {
        super(
            KEY + (service.loginMethods(provider)
                .contains(LoginMethod.OFFLINE) ? "offline_title" : "title"),
            provider,
            host,
            current,
            () -> result.accept(null));
        flow = new LoginFlow(provider, service, ui, this, result);
        subtitle = flow.supports(LoginMethod.OFFLINE) ? tr(KEY + "offline_notice") : root;
        username = host.editor(COMMON + "username", 256, Kind.TEXT);
        password = host.editor(COMMON + "password", 256, Kind.PASSWORD);
        answer = host.editor("wawelauth.gui.factor.code", 128, Kind.PASSWORD);
        if (initial != null) username.set(initial);
        focusDefault();
        if (registered) message(KEY + "status.after_register", Tone.SUCCESS);
    }

    @Override
    protected void opened() {
        if (flow.device == null || check(KEY + "error.provider_changed")) flow.opened();
    }

    @Override
    void detach() {
        if (flow.device != null) flow.device.close();
        flow.close();
        clearSecrets();
    }

    @Override
    public boolean editing() {
        return flow.ready() || input != null;
    }

    private void focusDefault() {
        focus(
            flow.supports(LoginMethod.PASSWORD) && !username.value()
                .trim()
                .isEmpty() ? password : username);
    }

    @Override
    protected void layout() {
        if (flow.device != null && input == null) {
            deviceLayout();
            return;
        }
        boolean offline = flow.supports(LoginMethod.OFFLINE);
        boolean oauth = flow.supports(LoginMethod.OAUTH) && input == null;
        boolean browserOnly = !flow.showForm() && input == null;
        if (input != null) {
            form(null, prompt, 1);
            place(answer, 0, inner);
        } else if (browserOnly) {
            form(subtitle, tr(KEY + (oauth ? "status.oauth_open_browser" : "status.microsoft_open_browser")), 0);
        } else {
            boolean secret = flow.supports(LoginMethod.PASSWORD);
            form(subtitle, null, secret ? 2 : 1);
            place(username, 0, inner);
            if (secret) place(password, 1, inner);
        }
        int count = oauth ? (browserOnly ? 3 : 4) : 2;
        action(0, count, "gui.cancel", Style.NORMAL, this::close);
        String label = input != null ? "continue" : browserOnly ? "open_browser" : offline ? "add" : "login";
        action(1, count, COMMON + label, Style.PRIMARY, editing() ? this::submit : null);
        if (oauth) {
            if (!browserOnly) action(2, count, COMMON + "oauth", Style.NORMAL, flow.ready() ? this::browser : null);
            action(count - 1, count, COMMON + "copy", Style.NORMAL, code == null ? null : this::copy);
        }
    }

    private void deviceLayout() {
        panelLayout(title, 240, 54, 1, true);
        boolean active = code != null && flow.device.host() != null;
        button(
            left + inner - COPY_WIDTH,
            bodyY + 14,
            COPY_WIDTH,
            tr(copyTicks > 0 ? copyLabel : KEY + "copy_code"),
            active ? Style.NORMAL : Style.DISABLED,
            active ? this::copy : null);
        action(0, 2, "gui.cancel", Style.NORMAL, this::close);
        boolean retry = flow.ready();
        action(
            1,
            2,
            retry ? KEY + "retry" : COMMON + "open_browser",
            Style.PRIMARY,
            retry ? this::browser : active ? this::openPage : null);
    }

    @Override
    void drawBody(Canvas canvas) {
        if (flow.device == null || input != null) {
            super.drawBody(canvas);
            return;
        }
        String domain = flow.device.host();
        if (domain != null) canvas.text(domain, left, bodyY - 4, inner, TEXT_SECONDARY, false);
        int w = inner - COPY_WIDTH - FORM_GAP;
        int y = bodyY + 14;
        canvas.fill(left, y, left + w, y + CONTROL_HEIGHT, FIELD);
        canvas.text(code == null ? "..." : code, left + 2, y + 5, w - 4, TEXT_PRIMARY, true);
    }

    private void openPage() {
        if (code != null && check(KEY + "error.provider_changed")) flow.device.open();
    }

    private void copy() {
        if (code == null || !check(KEY + "error.provider_changed")) return;
        boolean copied = host.copy(code);
        if (flow.device == null) return;
        copyLabel = copied ? COMMON + "copied" : "wawelauth.gui.factor.copy_failed";
        copyTicks = 40;
        update();
    }

    @Override
    public void tick() {
        if (copyTicks > 0 && --copyTicks == 0) update();
    }

    private void browser() {
        if (!flow.ready() || !check(KEY + "error.provider_changed")) return;
        clearSecrets();
        flow.browser(username.value());
    }

    @Override
    public void submit() {
        if (input == null && !flow.showForm()) {
            browser();
            return;
        }
        if (!editing() || !check(KEY + "error.provider_changed")) return;
        if (input != null) {
            answer.mask();
            input.submit(answer.value());
        } else {
            password.mask();
            flow.submit(username.value(), password.value());
        }
    }

    @Override
    public void prompt(String message, LoginFlow.Input request) {
        clearSecrets();
        prompt = message;
        input = request;
        focus(answer);
        super.text("", Tone.PROGRESS);
    }

    @Override
    public void text(String text, Tone tone) {
        if (input != null) clearSecrets();
        else if (!flow.ready()) password.clear();
        if (tone == Tone.ERROR) focusDefault();
        super.text(text, tone);
    }

    @Override
    public void deviceCode(String code) {
        this.code = code;
        copyTicks = 0;
        if (code != null && flow.device != null) message(KEY + "status.device_confirm", Tone.PROGRESS);
        else update();
    }

    @Override
    int progressColor() {
        return code != null ? TEXT_PRIMARY : TEXT_SECONDARY;
    }

    @Override
    public String tooltip(int x, int y) {
        if (code != null && input == null && flow.supports(LoginMethod.OAUTH)) {
            Control copy = controls.get(flow.device == null ? controls.size() - 1 : 0);
            if (x >= copy.x && x < copy.x + copy.width && y >= copy.y && y < copy.y + copy.height) return code;
        }
        return super.tooltip(x, y);
    }

    private void clearSecrets() {
        input = null;
        prompt = null;
        code = null;
        copyTicks = 0;
        password.clear();
        answer.clear();
    }
}
