package industries.angelic.wawelauth.client.gui;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.client.auth.LoginFlow;
import industries.angelic.wawelauth.client.auth.LoginStep;
import industries.angelic.wawelauth.client.auth.RegistrationFlow;
import industries.angelic.wawelauth.client.gui.FormPopup.Field;
import industries.angelic.wawelauth.wawelclient.LoginMethod;
import industries.angelic.wawelauth.wawelcore.config.RegistrationPolicy;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;

public class FormPopupTest extends FakeFormHost implements LoginFlow.Service {

    private final EnumSet<LoginMethod> methods = EnumSet.of(LoginMethod.PASSWORD);
    private final CompletableFuture<LoginStep> response = new CompletableFuture<>();
    private boolean current = true;
    private LoginFlow.Device device;
    private CompletableFuture<LoginStep> pending;
    private Consumer<String> publish;

    @Override
    public LoginFlow.Device device() {
        return device;
    }

    @Override
    public CompletableFuture<LoginStep> beginOAuth(String provider, String hint, Consumer<String> progress,
        Consumer<String> code) {
        if (device == null) return LoginFlow.Service.super.beginOAuth(provider, hint, progress, code);
        events.add("request");
        publish = code;
        return pending = new CompletableFuture<>();
    }

    private LoginPopup deviceLogin() {
        methods.clear();
        methods.add(LoginMethod.OAUTH);
        device = new LoginFlow.Device() {

            @Override
            public String host() {
                return "example.invalid";
            }

            @Override
            public void open() {
                events.add("open");
            }

            @Override
            public void close() {
                events.add("dismiss");
            }
        };
        return login(null);
    }

    @Override
    public EnumSet<LoginMethod> loginMethods(String ignored) {
        return methods;
    }

    @Override
    public CompletableFuture<Long> authenticate(String provider, String user, String pass) {
        Assert.assertEquals("", pass);
        events.add(user);
        return CompletableFuture.completedFuture(1L);
    }

    @Override
    public CompletableFuture<LoginStep> beginPassword(String provider, String user, String pass,
        Consumer<String> progress) {
        events.add(user);
        return response;
    }

    @Override
    public CompletableFuture<Long> microsoft(String provider, Consumer<String> progress) {
        events.add("browser");
        return new CompletableFuture<>();
    }

    @Override
    public CompletableFuture<Long> oauth(String provider, String hint, Consumer<String> progress,
        Consumer<String> code) {
        code.accept("sample");
        progress.accept("Waiting");
        return new CompletableFuture<>();
    }

    private LoginPopup login(String name) {
        LoginPopup popup = new LoginPopup(
            this,
            "Test",
            null,
            name,
            name != null,
            this,
            Runnable::run,
            () -> current,
            id -> events.add("result " + id));
        bind(popup);
        return popup;
    }

    private RegistrationPopup register(RegistrationFlow.Service service) {
        RegistrationPopup popup = new RegistrationPopup(
            this,
            "Test",
            "example",
            AccountActions.available(RegistrationPolicy.INVITE_ONLY, false, false),
            service,
            Runnable::run,
            () -> current,
            events::add);
        bind(popup);
        return popup;
    }

    @Test
    public void prefilledSignInUsesADistinctChallengeEditorAndOnlySubmitsOnce() {
        LoginPopup popup = login("Player");
        Field password = popup.fields.get(1);
        Assert.assertSame(password, focused);
        password.set("sample");
        popup.submit();
        popup.submit();
        Assert.assertNull(focused);
        Assert.assertEquals("", password.value());
        response.complete(LoginStep.prompt("Prompt\nOrigin", (code, progress) -> {
            events.add(code);
            return CompletableFuture.completedFuture(LoginStep.ready(() -> CompletableFuture.completedFuture(4L)));
        }));
        Assert.assertEquals(1, popup.fields.size());
        Field answer = focused;
        Assert.assertNotSame(password, answer);
        popup.submit();
        Assert.assertSame(answer, focused);
        answer.set("007");
        bind(popup);
        popup.submit();
        Assert.assertEquals("", answer.value());
        Assert.assertEquals(Arrays.asList("Player", "007", "result 4"), events);
    }

    @Test
    public void closingPendingLoginDiscardsLatePrompt() {
        LoginPopup popup = login("Player");
        focused.set("sample");
        popup.submit();
        popup.close();
        response.complete(LoginStep.prompt("ignored", (code, progress) -> null, () -> events.add("discarded")));
        Assert.assertEquals(Arrays.asList("Player", "result null", "discarded"), events);
    }

    @Test
    public void offlineAndBrowserOnlyDoNotShowPasswordEditors() {
        methods.clear();
        methods.add(LoginMethod.OFFLINE);
        LoginPopup offline = login(null);
        Assert.assertEquals(1, offline.fields.size());
        focused.set("Offline");
        offline.submit();
        methods.clear();
        methods.add(LoginMethod.MICROSOFT);
        LoginPopup popup = login(null);
        Assert.assertTrue(popup.fields.isEmpty());
        bind(popup);
        Assert.assertEquals(Arrays.asList("Offline", "result 1", "browser"), events);
    }

    @Test
    public void deviceCodeRemainsAvailableDuringProgressAndExpiresOnClose() {
        methods.add(LoginMethod.OAUTH);
        LoginPopup popup = login(null);
        Assert.assertNull(popup.controls.get(3).press);
        popup.controls.get(2).press.run();
        Runnable copy = popup.controls.get(3).press;
        copy.run();
        popup.close();
        copy.run();
        Assert.assertEquals(Arrays.asList("copy sample", "result null"), events);
    }

    @Test
    public void deviceFormStartsOnceAndReopensOnlyOnDemand() {
        LoginPopup popup = deviceLogin();
        Assert.assertTrue(popup.fields.isEmpty());
        Assert.assertNull(popup.controls.get(0).press);
        Assert.assertNull(popup.controls.get(2).press);
        publish.accept("  example  ");
        popup.init(320, 240, () -> focused = popup.takeFocus());
        Assert.assertEquals(Arrays.asList("request"), events);
        Runnable open = popup.controls.get(2).press;
        open.run();
        open.run();
        popup.controls.get(0).press.run();
        Assert.assertTrue(popup.controls.get(0).label.endsWith("copied"));
        for (int i = 0; i < 40; i++) popup.tick();
        Assert.assertTrue(popup.controls.get(0).label.endsWith("copy_code"));
        popup.controls.get(1).press.run();
        open.run();
        publish.accept("late");
        pending.complete(LoginStep.ready(() -> CompletableFuture.completedFuture(1L)));
        Assert.assertEquals(Arrays.asList("request", "open", "open", "copy example", "dismiss", "result null"), events);
    }

    @Test
    public void failedDeviceRequestRequiresExplicitRetryAndIgnoresOldProgress() {
        LoginPopup popup = deviceLogin();
        Consumer<String> expired = publish;
        publish.accept("first");
        pending.completeExceptionally(new IllegalStateException("expired"));
        bind(popup);
        Assert.assertEquals(Arrays.asList("request"), events);
        Assert.assertTrue(popup.controls.get(2).label.endsWith("retry"));
        popup.controls.get(2).press.run();
        expired.accept("old");
        Assert.assertNull(popup.controls.get(0).press);
        publish.accept("second");
        clipboardAvailable = false;
        popup.controls.get(0).press.run();
        Assert.assertTrue(popup.controls.get(0).label.endsWith("copy_failed"));
        pending.complete(LoginStep.ready(() -> CompletableFuture.completedFuture(2L)));
        Assert.assertEquals(Arrays.asList("request", "request", "result 2"), events);
        Assert.assertNull(popup.controls.get(0).press);
    }

    @Test
    public void changedProviderClosesDeviceRequestBeforeOpeningBrowser() {
        LoginPopup popup = deviceLogin();
        publish.accept("example");
        current = false;
        popup.controls.get(2).press.run();
        Assert.assertEquals(Arrays.asList("request", "dismiss"), events);
        Assert.assertNull(popup.controls.get(0).press);
        Assert.assertNull(popup.controls.get(2).press);
    }

    @Test
    public void registrationRequiresConfirmationAndInviteAndPreservesFocusOnFailure() {
        CompletableFuture<Void> reply = new CompletableFuture<>();
        RegistrationPopup popup = register((provider, user, pass, invite) -> {
            events.add(user + " " + invite);
            return reply;
        });
        focused.set(" Player ");
        popup.tab(false);
        focused = popup.takeFocus();
        focused.set("sample");
        int y = popup.controls.get(2).y;
        popup.submit();
        Assert.assertEquals(y, popup.controls.get(2).y);
        popup.fields.get(2)
            .set("sample");
        popup.submit();
        Assert.assertTrue(events.isEmpty());
        popup.controls.get(0).press.run();
        Field invite = popup.fields.get(3);
        Assert.assertSame(invite, focused);
        popup.submit();
        Assert.assertNull(focused);
        reply.completeExceptionally(new IllegalStateException("rejected"));
        Assert.assertSame(invite, focused);
        Assert.assertEquals(Arrays.asList("Player example"), events);
        popup.tab(true);
        Assert.assertSame(popup.fields.get(2), popup.takeFocus());
        current = false;
        popup.submit();
        Assert.assertFalse(popup.editing());
        for (int i = 1; i < 4; i++) Assert.assertEquals(
            "",
            popup.fields.get(i)
                .value());
    }

    @Test
    public void registrationOnlyOffersPrefillWhileProviderIsCurrent() {
        for (boolean changed : new boolean[] { false, true }) {
            CompletableFuture<Void> reply = new CompletableFuture<>();
            RegistrationPopup popup = register((provider, user, pass, invite) -> reply);
            focused.set(" Player ");
            for (int i = 1; i < 4; i++) popup.fields.get(i)
                .set("sample");
            popup.submit();
            current = !changed;
            reply.complete(null);
            for (int i = 1; i < 4; i++) Assert.assertEquals(
                "",
                popup.fields.get(i)
                    .value());
        }
        Assert.assertEquals(Arrays.asList("Player", null), events);
    }

    private final CompletableFuture<Void> operation = new CompletableFuture<>();

    private CredentialsPopup credentials(AccountActions actions) {
        CredentialsPopup popup = new CredentialsPopup(
            this,
            "Example",
            "Alex",
            actions,
            Runnable::run,
            () -> current,
            (old, next, code) -> {
                events.add("change " + old + " " + next + " " + code);
                return operation;
            },
            (old, code) -> {
                events.add("delete " + old + " " + code);
                return operation;
            },
            () -> events.add("factors"),
            () -> events.add("back"),
            () -> events.add("deleted"));
        bind(popup);
        return popup;
    }

    @Test
    public void changeValidatesBeforeDispatchAndClearsOnSubmit() {
        CredentialsPopup popup = credentials(AccountActions.LEGACY.withFactors());
        popup.fields.get(0)
            .set("before");
        popup.fields.get(1)
            .set("after");
        popup.fields.get(3)
            .set("007123");
        popup.controls.get(0).press.run();
        Assert.assertTrue(events.isEmpty());
        popup.fields.get(2)
            .set("after");
        Runnable change = popup.controls.get(0).press;
        change.run();
        change.run();
        popup.close();
        Assert.assertFalse(popup.editing());
        for (Field field : popup.fields) Assert.assertEquals("", field.value());
        for (PopupView.Control control : popup.controls) Assert.assertNull(control.press);
        operation.complete(null);
        Assert.assertTrue(popup.editing());
        Assert.assertEquals(Arrays.asList("change before after 007123"), events);
    }

    @Test
    public void deleteModalIsExclusiveAndCancelKeepsInput() {
        CredentialsPopup popup = credentials(AccountActions.LEGACY.withFactors());
        popup.controls.get(1).press.run();
        Assert.assertFalse(popup.confirming());
        popup.fields.get(0)
            .set("before");
        popup.fields.get(3)
            .set("example");
        Runnable factors = popup.controls.get(2).press;
        popup.controls.get(1).press.run();
        Assert.assertTrue(popup.confirming());
        Assert.assertFalse(popup.editing());
        bind(popup);
        Assert.assertNull(focused);
        Assert.assertEquals(2, popup.controls.size());
        factors.run();
        popup.submit();
        Runnable stale = popup.controls.get(1).press;
        popup.close();
        Assert.assertFalse(popup.confirming());
        Assert.assertSame(popup.fields.get(0), focused);
        popup.controls.get(1).press.run();
        stale.run();
        Assert.assertTrue(events.isEmpty());
        Runnable remove = popup.controls.get(1).press;
        remove.run();
        remove.run();
        popup.close();
        operation.complete(null);
        Assert.assertEquals(Arrays.asList("delete before example", "deleted"), events);
    }

    @Test
    public void confirmationRechecksAccountAndProvider() {
        CredentialsPopup popup = credentials(AccountActions.available(RegistrationPolicy.CLOSED, false, true));
        Assert.assertEquals(1, popup.fields.size());
        popup.fields.get(0)
            .set("before");
        popup.controls.get(0).press.run();
        current = false;
        popup.controls.get(1).press.run();
        Assert.assertFalse(popup.confirming());
        Assert.assertFalse(popup.editing());
        Assert.assertEquals(
            "",
            popup.fields.get(0)
                .value());
        popup.controls.get(1).press.run();
        Assert.assertEquals(Arrays.asList("back"), events);
    }

    @Test
    public void deletionFailureReturnsToEmptyForm() {
        CredentialsPopup popup = credentials(AccountActions.LEGACY);
        popup.fields.get(0)
            .set("before");
        popup.controls.get(1).press.run();
        popup.controls.get(1).press.run();
        operation.completeExceptionally(new IllegalStateException("Rejected"));
        Assert.assertTrue(popup.editing());
        Assert.assertEquals(
            "",
            popup.fields.get(0)
                .value());
        Assert.assertFalse(popup.confirming());
    }

    @Test
    public void changeOnlyProviderSkipsDeleteAndProof() {
        CredentialsPopup popup = credentials(AccountActions.available(RegistrationPolicy.CLOSED, true, false));
        Assert.assertEquals(3, popup.fields.size());
        Assert.assertEquals(2, popup.controls.size());
        Assert.assertEquals(popup.inner, popup.controls.get(0).width);
        popup.fields.get(0)
            .set("before");
        popup.close();
        Assert.assertEquals(
            "",
            popup.fields.get(0)
                .value());
        Assert.assertEquals(Arrays.asList("back"), events);
    }
}
