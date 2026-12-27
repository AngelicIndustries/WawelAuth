package industries.angelic.wawelauth.client.auth;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.wawelclient.LoginMethod;
import industries.angelic.wawelauth.wawelcore.config.RegistrationPolicy;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;

public class AccountFormTest implements AccountForm.View, LoginFlow.Service {

    private final Queue<Runnable> ui = new ArrayDeque<>();
    private final List<Long> signedIn = new ArrayList<>();
    private final List<String> registered = new ArrayList<>();
    private final EnumSet<LoginMethod> methods = EnumSet.noneOf(LoginMethod.class);
    private final CompletableFuture<Void> registration = new CompletableFuture<>();
    private CompletableFuture<Long> login = new CompletableFuture<>();
    private int calls;
    private Consumer<String> progress;
    private Consumer<String> code;
    private String prompt;
    private String status;
    private Tone tone;

    private void drain() {
        while (!ui.isEmpty()) ui.remove()
            .run();
    }

    @Override
    public void message(String key, Tone tone) {
        text(key, tone);
    }

    @Override
    public void text(String text, Tone tone) {
        this.status = text;
        this.tone = tone;
    }

    @Override
    public void deviceCode(String code) {
        prompt = code;
    }

    @Override
    public EnumSet<LoginMethod> loginMethods(String provider) {
        return methods;
    }

    @Override
    public CompletableFuture<Long> authenticate(String provider, String username, String password) {
        calls++;
        Assert.assertEquals("Alpha", provider);
        Assert.assertEquals("Player", username);
        Assert.assertEquals(methods.contains(LoginMethod.OFFLINE) ? "" : " fixture ", password);
        return login;
    }

    @Override
    public CompletableFuture<Long> microsoft(String provider, Consumer<String> progress) {
        calls++;
        Assert.assertEquals("Alpha", provider);
        this.progress = progress;
        return login;
    }

    @Override
    public CompletableFuture<Long> oauth(String provider, String hint, Consumer<String> progress,
        Consumer<String> code) {
        calls++;
        Assert.assertEquals("Alpha", provider);
        Assert.assertEquals("Player", hint);
        this.progress = progress;
        this.code = code;
        return login;
    }

    private LoginFlow open(LoginMethod... offered) {
        methods.addAll(Arrays.asList(offered));
        return new LoginFlow("Alpha", this, ui::add, this, signedIn::add);
    }

    private RegistrationFlow registration(AccountActions actions) {
        return new RegistrationFlow("Alpha", actions, (provider, username, password, invite) -> {
            calls++;
            Assert.assertEquals("Alpha", provider);
            Assert.assertEquals("Player", username);
            Assert.assertEquals(" fixture ", password);
            Assert.assertEquals(actions.requiresInvite() ? "invite" : "", invite);
            return registration;
        }, ui::add, this, registered::add);
    }

    @Test
    public void offlineTrimsTheNameAndNeverForwardsPasswordText() {
        LoginFlow flow = open(LoginMethod.OFFLINE);
        Assert.assertTrue(flow.showForm());
        flow.submit(" Player ", "unused");
        Assert.assertEquals("wawelauth.gui.login.status.creating_offline", status);
        flow.submit(" Player ", "");
        login.complete(17L);
        Assert.assertTrue(signedIn.isEmpty());
        Assert.assertFalse(flow.ready());
        drain();
        flow.submit(" Player ", "");
        Assert.assertEquals(1, calls);
        Assert.assertEquals(Collections.singletonList(17L), signedIn);
    }

    @Test
    public void passwordAndBrowserShareOnePendingAttempt() {
        LoginFlow flow = open(LoginMethod.PASSWORD, LoginMethod.OAUTH);
        flow.opened();
        flow.submit(" ", "x");
        Assert.assertEquals("wawelauth.gui.login.error.username_required", status);
        flow.submit(" Player ", "");
        Assert.assertEquals("wawelauth.gui.login.error.password_required", status);
        Assert.assertEquals(Tone.ERROR, tone);
        Assert.assertEquals(0, calls);
        flow.submit(" Player ", " fixture ");
        flow.browser("Player");
        Assert.assertEquals(1, calls);
        Assert.assertNull(progress);
        Assert.assertEquals(Tone.PROGRESS, tone);
    }

    @Test
    public void missingProviderAndUnavailableMethodsCannotSubmit() {
        LoginFlow empty = new LoginFlow(null, this, ui::add, this, signedIn::add);
        empty.submit("Player", " fixture ");
        Assert.assertEquals("wawelauth.gui.login.error.no_provider", status);
        LoginFlow flow = open(LoginMethod.PASSWORD);
        methods.add(LoginMethod.OAUTH);
        flow.browser("Player");
        Assert.assertEquals("wawelauth.gui.login.error.oauth_only", status);
        Assert.assertEquals(0, calls);
    }

    @Test
    public void microsoftStartsOnOpenUnlessAlreadyDismissed() {
        LoginFlow dismissed = open(LoginMethod.MICROSOFT);
        dismissed.close();
        dismissed.opened();
        Assert.assertEquals(0, calls);
        LoginFlow flow = open(LoginMethod.MICROSOFT);
        Assert.assertFalse(flow.showForm());
        flow.submit("Player", " fixture ");
        flow.opened();
        flow.opened();
        Assert.assertEquals(1, calls);
        progress.accept("waiting");
        Assert.assertEquals("wawelauth.gui.login.status.microsoft_opening", status);
        drain();
        Assert.assertEquals("waiting", status);
    }

    @Test
    public void latePromptAndProgressFromFailedAttemptCannotReplaceRetry() {
        LoginFlow flow = open(LoginMethod.OAUTH, LoginMethod.PASSWORD);
        flow.browser(" Player ");
        Consumer<String> oldCode = code;
        Consumer<String> oldProgress = progress;
        code.accept(" fixture ");
        Assert.assertNull(prompt);
        drain();
        Assert.assertEquals("fixture", prompt);
        login.completeExceptionally(new CompletionException(new IllegalStateException("try again")));
        drain();
        Assert.assertNull(prompt);
        Assert.assertEquals("try again", status);
        Assert.assertTrue(flow.ready());
        oldCode.accept("queued");
        login = new CompletableFuture<>();
        flow.browser("Player");
        progress.accept("retry");
        code.accept("new");
        oldProgress.accept("stale");
        oldCode.accept("stale");
        drain();
        Assert.assertEquals("new", prompt);
        Assert.assertEquals("retry", status);
        login.complete(8L);
        drain();
        Assert.assertNull(prompt);
        Assert.assertEquals("", status);
        Assert.assertEquals(Collections.singletonList(8L), signedIn);
    }

    @Test
    public void closingDetachesQueuedAndFutureUpdatesEvenWhenAnotherOpeningUsesTheSameView() {
        LoginFlow flow = open(LoginMethod.OAUTH);
        flow.browser("Player");
        code.accept("fixture");
        drain();
        progress.accept("late");
        login.complete(8L);
        flow.close();
        flow.close();
        Assert.assertNull(prompt);
        login = new CompletableFuture<>();
        LoginFlow reopened = open(LoginMethod.OAUTH);
        Consumer<String> previous = code;
        reopened.browser("Player");
        previous.accept("late");
        drain();
        Assert.assertTrue(signedIn.isEmpty());
        Assert.assertNull(prompt);
        Assert.assertEquals("wawelauth.gui.login.status.oauth_opening", status);
    }

    @Test
    public void registrationChecksEveryFieldBeforeDispatchAndKeepsProvider() {
        RegistrationFlow flow = registration(AccountActions.available(RegistrationPolicy.INVITE_ONLY, false, false));
        flow.submit(" ", "", "", "");
        Assert.assertEquals("wawelauth.gui.register.error.username_required", status);
        flow.submit("Player", "", "", "");
        Assert.assertEquals("wawelauth.gui.register.error.password_required", status);
        flow.submit("Player", " fixture ", "fixture", "");
        Assert.assertEquals("wawelauth.gui.register.error.password_mismatch", status);
        flow.submit("Player", " fixture ", " fixture ", " ");
        Assert.assertEquals("wawelauth.gui.register.hint.invite_required", status);
        Assert.assertEquals(0, calls);
        flow.submit(" Player ", " fixture ", " fixture ", " invite ");
        flow.submit("Player", " fixture ", " fixture ", "invite");
        registration.complete(null);
        Assert.assertTrue(registered.isEmpty());
        drain();
        Assert.assertEquals(1, calls);
        Assert.assertEquals(Collections.singletonList("Alpha"), registered);
        Assert.assertFalse(flow.ready());
    }

    @Test
    public void discoveryMustAllowRegistration() {
        for (AccountActions actions : Arrays.asList(
            AccountActions.PENDING,
            AccountActions.DISABLED,
            AccountActions.FAILED,
            AccountActions.UNSUPPORTED,
            AccountActions.available(RegistrationPolicy.CLOSED, true, true))) {
            registration(actions).submit("Player", " fixture ", " fixture ", "");
        }
        Assert.assertEquals(0, calls);
    }

    @Test
    public void closingBeforeRegistrationCompletesSuppressesFollowUpLogin() {
        RegistrationFlow flow = registration(AccountActions.LEGACY);
        flow.submit("Player", " fixture ", " fixture ", "");
        Assert.assertEquals(1, calls);
        flow.close();
        registration.complete(null);
        drain();
        Assert.assertTrue(registered.isEmpty());
        Assert.assertFalse(flow.ready());
    }

    @Test
    public void immediateServiceFailureAllowsRetry() {
        RegistrationFlow flow = new RegistrationFlow("Alpha", AccountActions.LEGACY, (p, u, password, invite) -> {
            if (++calls == 1) throw new IllegalStateException("unavailable");
            return CompletableFuture.completedFuture(null);
        }, ui::add, this, registered::add);
        flow.submit("Player", "x", "x", "");
        Assert.assertTrue(flow.ready());
        Assert.assertEquals("unavailable", status);
        Assert.assertEquals(Tone.ERROR, tone);
        flow.submit("Player", "x", "x", "");
        drain();
        Assert.assertEquals(Collections.singletonList("Alpha"), registered);
    }

    @Test
    public void prefillRecognizesOnlyInvitationsAndExplicitPasteAllowsCustomFormats() {
        String generated = "aaaaa-bbbbb-ccccc-ddddd";
        Assert.assertEquals(generated, RegistrationFlow.inviteFromClipboard("Invite \u00a7a" + generated + "!", false));
        Assert.assertEquals("abcdefghijklmnop", RegistrationFlow.inviteFromClipboard(" abcdefghijklmnop ", false));
        Assert.assertEquals("", RegistrationFlow.inviteFromClipboard(" other text ", false));
        Assert.assertEquals("other text", RegistrationFlow.inviteFromClipboard(" other text ", true));
        Assert.assertEquals("", RegistrationFlow.inviteFromClipboard(null, true));
    }
}
