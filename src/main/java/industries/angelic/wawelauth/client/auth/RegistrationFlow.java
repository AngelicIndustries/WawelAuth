package industries.angelic.wawelauth.client.auth;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import industries.angelic.wawelauth.wawelcore.data.AccountActions;

/** The invitation policy and follow-up login belong to the provider that opened the form. */
public final class RegistrationFlow extends AccountForm<Void, AccountForm.View> {

    public interface Service {

        CompletableFuture<Void> register(String provider, String username, String password, String invite);
    }

    private static final Pattern GENERATED = Pattern.compile("\\b[A-Za-z0-9_-]{5}(?:-[A-Za-z0-9_-]{5}){3}\\b");
    private static final Pattern SIMPLE = Pattern.compile("^[A-Za-z0-9_-]{16,128}$");

    private final Service service;
    private final AccountActions actions;

    public RegistrationFlow(String provider, AccountActions actions, Service service, Executor ui, View view,
        Consumer<String> registered) {
        super(provider, ui, view, ignored -> registered.accept(provider));
        this.actions = actions;
        this.service = service;
    }

    public void submit(String username, String password, String confirm, String invite) {
        if (!ready() || !actions.canRegister()) return;
        String name = username.trim();
        String token = invite.trim();
        if (provider.isEmpty()) {
            error("wawelauth.gui.register.error.no_provider");
        } else if (name.isEmpty()) {
            error("wawelauth.gui.register.error.username_required");
        } else if (password.isEmpty()) {
            error("wawelauth.gui.register.error.password_required");
        } else if (!password.equals(confirm)) {
            error("wawelauth.gui.register.error.password_mismatch");
        } else if (actions.requiresInvite() && token.isEmpty()) {
            error("wawelauth.gui.register.hint.invite_required");
        } else {
            start("wawelauth.gui.register.status.registering", () -> service.register(provider, name, password, token));
        }
    }

    /** Automatic prefill accepts recognized tokens only. Explicit paste also accepts custom formats. */
    public static String inviteFromClipboard(String clipboard, boolean explicit) {
        if (clipboard == null) return "";
        String trimmed = clipboard.replaceAll("(?i)\u00a7[0-9A-FK-OR]", "")
            .trim();
        Matcher generated = GENERATED.matcher(trimmed);
        if (generated.find()) return generated.group();
        if (SIMPLE.matcher(trimmed)
            .matches()) return trimmed;
        return explicit ? clipboard.trim() : "";
    }
}
