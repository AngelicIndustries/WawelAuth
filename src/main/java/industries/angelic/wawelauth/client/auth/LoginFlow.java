package industries.angelic.wawelauth.client.auth;

import java.util.EnumSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import industries.angelic.wawelauth.wawelclient.LoginMethod;

/** Submits one of the methods offered for this provider. Success identifies the saved account by ID. */
public final class LoginFlow extends AccountForm<Long> {

    public interface Service {

        EnumSet<LoginMethod> loginMethods(String provider);

        CompletableFuture<Long> authenticate(String provider, String username, String password);

        CompletableFuture<Long> microsoft(String provider, Consumer<String> progress);

        CompletableFuture<Long> oauth(String provider, String hint, Consumer<String> progress, Consumer<String> code);
    }

    private final Service service;
    private final EnumSet<LoginMethod> methods;

    public LoginFlow(String provider, Service service, Executor ui, View view, Consumer<Long> success) {
        super(provider, ui, view, success);
        this.service = service;
        this.methods = service.loginMethods(this.provider)
            .clone();
    }

    public boolean supports(LoginMethod method) {
        return methods.contains(method);
    }

    public boolean showForm() {
        return supports(LoginMethod.OFFLINE) || supports(LoginMethod.PASSWORD);
    }

    public void opened() {
        if (supports(LoginMethod.MICROSOFT)) browser("");
    }

    public void submit(String username, String password) {
        if (!ready()) return;
        String name = username.trim();
        if (provider.isEmpty()) {
            error("wawelauth.gui.login.error.no_provider");
        } else if (!showForm()) {
            return;
        } else if (name.isEmpty()) {
            error("wawelauth.gui.login.error.username_required");
        } else if (supports(LoginMethod.OFFLINE)) {
            start("wawelauth.gui.login.status.creating_offline", () -> service.authenticate(provider, name, ""));
        } else if (password.isEmpty()) {
            error("wawelauth.gui.login.error.password_required");
        } else {
            start("wawelauth.gui.login.status.authenticating", () -> service.authenticate(provider, name, password));
        }
    }

    public void browser(String hint) {
        if (!ready()) return;
        if (provider.isEmpty()) {
            error("wawelauth.gui.login.error.no_provider");
        } else if (supports(LoginMethod.MICROSOFT)) {
            start("wawelauth.gui.login.status.microsoft_opening", () -> service.microsoft(provider, progress()));
        } else if (supports(LoginMethod.OAUTH)) {
            start(
                "wawelauth.gui.login.status.oauth_opening",
                () -> service.oauth(provider, hint.trim(), progress(), updates(LoginFlow::showCode)));
        } else {
            error("wawelauth.gui.login.error.oauth_only");
        }
    }

    private static void showCode(View view, String code) {
        String trimmed = code == null ? "" : code.trim();
        view.deviceCode(trimmed.isEmpty() ? null : trimmed);
    }

    private Consumer<String> progress() {
        return updates((view, text) -> view.text(text, Tone.PROGRESS));
    }
}
