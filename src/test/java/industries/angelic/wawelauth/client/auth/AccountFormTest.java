package industries.angelic.wawelauth.client.auth;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.picker.AccountPicker;
import industries.angelic.wawelauth.client.picker.AccountPicker.Effect;
import industries.angelic.wawelauth.client.picker.AccountPicker.Row;
import industries.angelic.wawelauth.client.picker.AccountPicker.Target;
import industries.angelic.wawelauth.client.picker.PickerList;
import industries.angelic.wawelauth.wawelclient.LoginMethod;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelcore.config.RegistrationPolicy;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;

public class AccountFormTest implements LoginFlow.View, LoginFlow.Service {

    private final Queue<Runnable> ui = new ArrayDeque<>();
    private final List<Long> signedIn = new ArrayList<>();
    private final List<String> registered = new ArrayList<>();
    private final EnumSet<LoginMethod> methods = EnumSet.noneOf(LoginMethod.class);
    private final CompletableFuture<Void> registration = new CompletableFuture<>();
    private CompletableFuture<Long> login = new CompletableFuture<>();
    private Attempt attempt;
    private int calls;
    private Consumer<String> progress;
    private Consumer<String> code;
    private String prompt;
    private LoginFlow.Input field;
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
        field = null;
        this.status = text;
        this.tone = tone;
    }

    @Override
    public void prompt(String message, LoginFlow.Input input) {
        text(message, Tone.PROGRESS);
        field = input;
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

    @Override
    public CompletableFuture<LoginStep> beginOAuth(String provider, String hint, Consumer<String> progress,
        Consumer<String> code) {
        if (attempt == null) return LoginFlow.Service.super.beginOAuth(provider, hint, progress, code);
        return attempt.prompt;
    }

    @Override
    public CompletableFuture<LoginStep> beginPassword(String provider, String username, String password,
        Consumer<String> progress) {
        if (attempt == null) return LoginFlow.Service.super.beginPassword(provider, username, password, progress);
        Assert.assertEquals("Alpha", provider);
        Assert.assertEquals("Player", username);
        Assert.assertEquals(" fixture ", password);
        attempt.starts++;
        attempt.opening = progress;
        return attempt.prompt;
    }

    private static final class Attempt {

        final CompletableFuture<LoginStep> prompt = new CompletableFuture<>();
        final CompletableFuture<LoginStep> checked = new CompletableFuture<>();
        final CompletableFuture<Long> saved = new CompletableFuture<>();
        Consumer<String> opening;
        Consumer<String> checking;
        int starts;
        int answers;
        int saves;

        LoginStep question() {
            return LoginStep.prompt("Choose a color", this::answer);
        }

        CompletableFuture<LoginStep> answer(String input, Consumer<String> progress) {
            Assert.assertEquals(" blue ", input);
            answers++;
            checking = progress;
            return checked;
        }

        CompletableFuture<Long> save() {
            saves++;
            return saved;
        }
    }

    private LoginFlow.Input requestInput(LoginFlow flow) {
        attempt = new Attempt();
        flow.submit(" Player ", " fixture ");
        attempt.prompt.complete(attempt.question());
        drain();
        Assert.assertNotNull(field);
        return field;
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
    public void promptBindsThenExplicitPickerConfirmationResumesExactlyOnce() {
        methods.add(LoginMethod.PASSWORD);
        Row account = new Row(34, "Alpha", "Alpha", new UUID(0, 34), "Player", AccountStatus.VALID);
        AccountPicker loginPicker = new AccountPicker(Target.JOIN, -1, Collections.emptyList());
        List<AccountPicker> reopened = new ArrayList<>();
        LoginFlow flow = new LoginFlow("Alpha", this, ui::add, this, id -> {
            Assert.assertEquals(account.id, id.longValue());
            Assert.assertEquals(Effect.SAVE_AND_SHOW_BOUND, loginPicker.select(account, account, -1, true));
            reopened.add(new AccountPicker(loginPicker.target, id, Collections.singletonList(account)));
        });
        LoginFlow.Input answer = requestInput(flow);
        answer.submit(" blue ");
        answer.submit(" blue ");
        attempt.checked.complete(LoginStep.ready(attempt::save));
        drain();
        Assert.assertNull(field);
        Assert.assertTrue(reopened.isEmpty());
        attempt.saved.complete(account.id);
        drain();
        Assert.assertEquals(1, attempt.saves);
        Assert.assertEquals(1, reopened.size());
        AccountPicker picker = reopened.get(0);
        Runnable unexpected = () -> Assert.fail("Unexpected transition");
        loginPicker.resumeJoin(account, account.id, unexpected, unexpected);
        picker.resumeJoin(account, account.id, unexpected, unexpected);
        PickerList list = new PickerList(picker);
        Row selected = list.row(list.focus());
        Assert.assertEquals(Effect.SAVE_AND_JOIN, picker.select(selected, account, account.id, false));
        Assert.assertEquals(Effect.IGNORE, picker.select(selected, account, account.id, false));
        Runnable transition = () -> picker.resumeJoin(account, account.id, unexpected, () -> {
            signedIn.add(account.id);
            picker.resumeJoin(account, account.id, unexpected, unexpected);
        });
        picker.cancel(); // Closing the old screen is part of the transition.
        transition.run();
        transition.run();
        Assert.assertEquals(Collections.singletonList(account.id), signedIn);
    }

    @Test
    public void ordinaryPasswordLoginStillCompletesWithoutAPrompt() {
        LoginFlow flow = open(LoginMethod.PASSWORD);
        flow.submit("Player", " fixture ");
        login.complete(52L);
        drain();
        Assert.assertNull(field);
        Assert.assertEquals(Collections.singletonList(52L), signedIn);
        Assert.assertEquals(1, calls);
    }

    @Test
    public void followUpPromptSupersedesFirstInputWithinOneAttempt() {
        LoginFlow flow = open(LoginMethod.PASSWORD);
        LoginFlow.Input first = requestInput(flow);
        first.submit(" blue ");
        attempt.checked.complete(LoginStep.prompt("Choose a number", (number, progress) -> {
            Assert.assertEquals("007", number);
            return CompletableFuture.completedFuture(LoginStep.ready(attempt::save));
        }));
        drain();
        first.submit(" blue ");
        Assert.assertEquals("Choose a number", status);
        Assert.assertEquals(1, attempt.answers);
        Assert.assertEquals(0, attempt.saves);
        field.submit("007");
        drain();
        attempt.saved.complete(34L);
        drain();
        Assert.assertEquals(1, attempt.saves);
        Assert.assertEquals(Collections.singletonList(34L), signedIn);
    }

    @Test
    public void manualInputAndSaveEachRunOnceOnTheCurrentAttempt() {
        LoginFlow flow = open(LoginMethod.PASSWORD, LoginMethod.OAUTH);
        flow.submit("Player", "");
        Assert.assertTrue(flow.ready());
        attempt = new Attempt();
        flow.submit(" Player ", " fixture ");
        flow.submit(" Player ", " fixture ");
        Assert.assertEquals(1, attempt.starts);
        attempt.opening.accept("opening");
        drain();
        Assert.assertEquals("opening", status);
        attempt.prompt.complete(attempt.question());
        attempt.opening.accept("late");
        Assert.assertNull(field);
        drain();
        Assert.assertEquals("Choose a color", status);
        LoginFlow.Input input = field;
        input.submit(" ");
        Assert.assertSame(input, field);
        flow.browser("Player");
        Assert.assertEquals(0, calls);
        input.submit(" blue ");
        input.submit(" blue ");
        Assert.assertNull(field);
        Assert.assertEquals(1, attempt.answers);
        attempt.checking.accept("checking");
        attempt.opening.accept("late");
        drain();
        Assert.assertEquals("checking", status);
        attempt.checked.complete(LoginStep.ready(attempt::save));
        Assert.assertEquals(0, attempt.saves);
        drain();
        Assert.assertEquals(1, attempt.saves);
        Assert.assertTrue(signedIn.isEmpty());
        attempt.saved.complete(41L);
        attempt.checking.accept("late");
        drain();
        input.submit(" blue ");
        flow.submit(" Player ", " fixture ");
        Assert.assertFalse(flow.ready());
        Assert.assertEquals("", status);
        Assert.assertEquals(Collections.singletonList(41L), signedIn);
        Assert.assertEquals(1, attempt.starts);
        Assert.assertEquals(1, attempt.answers);
        Assert.assertEquals(1, attempt.saves);
    }

    @Test
    public void closeInvalidatesManualInputAndPendingSave() {
        LoginFlow dismissed = open(LoginMethod.PASSWORD, LoginMethod.OAUTH);
        LoginFlow.Input input = requestInput(dismissed);
        dismissed.close();
        input.submit(" blue ");
        Assert.assertEquals(0, attempt.answers);
        LoginFlow flow = open(LoginMethod.PASSWORD, LoginMethod.OAUTH);
        requestInput(flow).submit(" blue ");
        attempt.checked.complete(LoginStep.ready(attempt::save));
        flow.close();
        attempt.checking.accept("late");
        drain();
        Assert.assertEquals(0, attempt.saves);
        Assert.assertTrue(signedIn.isEmpty());
        Assert.assertEquals("", status);
    }

    @Test
    public void retryRejectsPreviousInputAndProgress() {
        LoginFlow flow = open(LoginMethod.PASSWORD, LoginMethod.OAUTH);
        LoginFlow.Input old = requestInput(flow);
        old.submit(" blue ");
        Attempt failed = attempt;
        failed.checked.completeExceptionally(new IllegalStateException("retry"));
        drain();
        Assert.assertTrue(flow.ready());
        Assert.assertEquals("retry", status);
        Assert.assertEquals(Tone.ERROR, tone);
        LoginFlow.Input current = requestInput(flow);
        old.submit(" blue ");
        failed.checking.accept("late");
        drain();
        Assert.assertSame(current, field);
        Assert.assertEquals("Choose a color", status);
        Assert.assertEquals(1, failed.answers);
        Assert.assertEquals(0, failed.saves);
        current.submit(" blue ");
        attempt.checked.complete(LoginStep.ready(attempt::save));
        attempt.saved.complete(42L);
        drain();
        Assert.assertEquals(Collections.singletonList(42L), signedIn);
    }

    @Test
    public void closingAfterSaveDispatchDetachesTheResult() {
        LoginFlow flow = open(LoginMethod.PASSWORD, LoginMethod.OAUTH);
        requestInput(flow).submit(" blue ");
        attempt.checked.complete(LoginStep.ready(attempt::save));
        drain();
        Assert.assertEquals(1, attempt.saves);
        flow.close();
        attempt.saved.complete(42L);
        drain();
        Assert.assertTrue(signedIn.isEmpty());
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
    public void closingBeforeBrowserApprovalIsDeliveredPreventsSavingTheAccount() {
        attempt = new Attempt();
        LoginFlow flow = open(LoginMethod.OAUTH);
        flow.browser("Player");
        attempt.prompt.complete(LoginStep.ready(attempt::save));
        flow.close();
        drain();
        Assert.assertEquals(0, attempt.saves);
        Assert.assertTrue(signedIn.isEmpty());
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
    public void openRegistrationCanRetryWithoutAnOptionalInvitation() {
        List<String> invites = new ArrayList<>();
        AccountActions open = AccountActions.available(RegistrationPolicy.OPEN, true, true);
        RegistrationFlow flow = new RegistrationFlow("Alpha", open, (p, u, password, invite) -> {
            invites.add(invite);
            return invites.size() == 1 ? registration : CompletableFuture.completedFuture(null);
        }, ui::add, this, registered::add);
        flow.submit("Player", "x", "x", " expired ");
        registration.completeExceptionally(new IllegalArgumentException("Invitation expired"));
        flow.submit("Player", "x", "x", "duplicate");
        drain();
        Assert.assertTrue(flow.ready());
        Assert.assertEquals(Tone.ERROR, tone);
        Assert.assertEquals("Invitation expired", status);
        Assert.assertTrue(registered.isEmpty());
        flow.submit("Player", "x", "x", " ");
        drain();
        Assert.assertEquals(Arrays.asList("expired", ""), invites);
        Assert.assertEquals(Collections.singletonList("Alpha"), registered);
        Assert.assertTrue(signedIn.isEmpty());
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
