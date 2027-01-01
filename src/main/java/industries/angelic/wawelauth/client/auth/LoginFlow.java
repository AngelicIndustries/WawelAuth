package industries.angelic.wawelauth.client.auth;

import java.util.EnumSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import industries.angelic.wawelauth.wawelclient.LoginMethod;

/** Submits one of the methods offered for this provider. Success identifies the saved account by ID. */
public final class LoginFlow extends AccountForm<Long, LoginFlow.View> {

    public interface View extends AccountForm.View {

        /** Bind the field and its submit action to this particular prompt. */
        void prompt(String message, Input input);
    }

    /** Optional screen-owned device grant. The service retains the verification URI. */
    public interface Device {

        String host();

        void open();

        void close();
    }

    public interface Service {

        default Device device() {
            return null;
        }

        EnumSet<LoginMethod> loginMethods(String provider);

        CompletableFuture<Long> authenticate(String provider, String username, String password);

        CompletableFuture<Long> microsoft(String provider, Consumer<String> progress);

        CompletableFuture<Long> oauth(String provider, String hint, Consumer<String> progress, Consumer<String> code);

        default CompletableFuture<LoginStep> beginOAuth(String provider, String hint, Consumer<String> progress,
            Consumer<String> code) {
            return oauth(provider, hint, progress, code)
                .thenApply(id -> LoginStep.ready(() -> CompletableFuture.completedFuture(id)));
        }

        /** Legacy providers already persist the account during authenticate. */
        default CompletableFuture<LoginStep> beginPassword(String provider, String username, String password,
            Consumer<String> progress) {
            return authenticate(provider, username, password)
                .thenApply(id -> LoginStep.ready(() -> CompletableFuture.completedFuture(id)));
        }
    }

    private static final String AUTHENTICATING = "wawelauth.gui.login.status.authenticating";

    public final Device device;
    private final Service service;
    private final EnumSet<LoginMethod> methods;

    public LoginFlow(String provider, Service service, Executor ui, View view, Consumer<Long> success) {
        super(provider, ui, view, success);
        this.service = service;
        device = service.device();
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
        if (device != null || supports(LoginMethod.MICROSOFT)) browser("");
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
            start(AUTHENTICATING, () -> service.beginPassword(provider, name, password, progress()), this::advance);
        }
    }

    private void advance(LoginStep step) {
        if (step.reply == null) start(AUTHENTICATING, step.save);
        else {
            Input input = new Input(step);
            prompt(input, view -> view.prompt(step.message, input));
        }
    }

    @Override
    void discard(Object request) {
        if (request instanceof Input) ((Input) request).step.cancel.run();
        if (request instanceof LoginStep) ((LoginStep) request).cancel.run();
    }

    public final class Input {

        private final LoginStep step;

        private Input(LoginStep step) {
            this.step = step;
        }

        public void submit(String value) {
            if (currentRequest() != this || value == null
                || value.trim()
                    .isEmpty())
                return;
            start(AUTHENTICATING, () -> step.reply.answer(value, progress()), LoginFlow.this::advance);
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
                device == null ? "wawelauth.gui.login.status.oauth_opening"
                    : "wawelauth.gui.login.status.oauth_request_device_code",
                () -> service.beginOAuth(provider, hint.trim(), progress(), updates(LoginFlow::showCode)),
                this::advance);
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
