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
    private final LoginFlow flow;
    private final Field username, password, answer;
    private final String subtitle;
    private LoginFlow.Input input;
    private String prompt, code;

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

    /** On hosts that start Microsoft sign-in on opening, do this once, after binding the widgets. */
    public void opened() {
        flow.opened();
    }

    @Override
    void detach() {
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

    private void copy() {
        if (code != null) host.copy(code);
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
        update();
    }

    @Override
    int progressColor() {
        return code != null ? TEXT_PRIMARY : TEXT_SECONDARY;
    }

    @Override
    public String tooltip(int x, int y) {
        if (code != null && input == null && flow.supports(LoginMethod.OAUTH)) {
            Control copy = controls.get(controls.size() - 1);
            if (x >= copy.x && x < copy.x + copy.width && y >= copy.y && y < copy.y + copy.height) return code;
        }
        return super.tooltip(x, y);
    }

    private void clearSecrets() {
        input = null;
        prompt = null;
        code = null;
        password.clear();
        answer.clear();
    }
}
