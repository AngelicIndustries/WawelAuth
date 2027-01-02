package industries.angelic.wawelauth.wawelclient;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.junit.After;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import industries.angelic.wawelauth.client.auth.AccountForm;
import industries.angelic.wawelauth.client.auth.LoginFlow;
import industries.angelic.wawelauth.client.gui.FactorFlow;
import industries.angelic.wawelauth.client.gui.FactorFlow.Stage;
import industries.angelic.wawelauth.client.gui.FactorPopup;
import industries.angelic.wawelauth.client.gui.FakeFormHost;
import industries.angelic.wawelauth.client.gui.FormPopup;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.data.ProviderType;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilHttpClient;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilRequestException;
import industries.angelic.wawelauth.wawelclient.oauth.DeviceOAuthClient;
import industries.angelic.wawelauth.wawelclient.oauth.MicrosoftOAuthClient;
import industries.angelic.wawelauth.wawelclient.oauth.ProviderOAuthClient;
import industries.angelic.wawelauth.wawelclient.storage.ClientAccountDAO;
import industries.angelic.wawelauth.wawelclient.storage.ClientProviderDAO;
import industries.angelic.wawelauth.wawelclient.storage.sqlite.ClientDatabase;
import industries.angelic.wawelauth.wawelclient.storage.sqlite.SqliteClientAccountDAO;
import industries.angelic.wawelauth.wawelclient.storage.sqlite.SqliteClientProviderDAO;
import industries.angelic.wawelauth.wawelcore.config.RegistrationPolicy;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;
import industries.angelic.wawelauth.wawelcore.data.TextureType;
import industries.angelic.wawelauth.wawelcore.ping.AccountActionMetadata;

public class AccountManagerTest {

    private static final String AUTH = "https://alpha.example/authserver";

    private final RecordingHttpClient http = new RecordingHttpClient();
    private final InMemoryAccountDao accounts = new InMemoryAccountDao();
    private final SingleProviderDao providers = new SingleProviderDao();
    private final AccountManager manager = new AccountManager(accounts, providers, http);

    @After
    public void shutdown() {
        manager.shutdown();
    }

    @Test
    public void missingAccountFailsOnWorkerWithoutCallingProvider() {
        for (CompletableFuture<?> operation : Arrays.asList(
            manager.refreshAccount(404),
            manager.deleteTextures(404),
            manager.changePassword(404, "", ""),
            manager.removeAccount(404))) {
            ExecutionException failure = Assert
                .assertThrows(ExecutionException.class, () -> operation.get(5, TimeUnit.SECONDS));
            Assert.assertTrue(failure.getCause() instanceof IllegalArgumentException);
            Assert.assertEquals(
                "Account not found: 404",
                failure.getCause()
                    .getMessage());
        }
        Assert.assertTrue(http.urls.isEmpty());
    }

    @Test
    public void launcherSessionIsNotRefreshed() throws Exception {
        long id = accounts.create(account(null));

        AccountStatus status = manager.refreshAccount(id)
            .get(5, TimeUnit.SECONDS);

        Assert.assertEquals(AccountStatus.EXPIRED, status);
        Assert.assertEquals(Arrays.asList(AUTH + "/validate"), http.urls);
        Assert.assertEquals(
            "launcher-token",
            accounts.findById(id)
                .getAccessToken());
    }

    @Test
    public void ownSessionIsRefreshed() throws Exception {
        long id = accounts.create(account("own-client"));

        AccountStatus status = manager.refreshAccount(id)
            .get(5, TimeUnit.SECONDS);

        Assert.assertEquals(AccountStatus.REFRESHED, status);
        Assert.assertEquals(Arrays.asList(AUTH + "/validate", AUTH + "/refresh"), http.urls);
        Assert.assertEquals(
            "refreshed-token",
            accounts.findById(id)
                .getAccessToken());
    }

    @Test
    public void removingLauncherSessionKeepsItValid() throws Exception {
        long id = accounts.create(account(null));

        manager.removeAccount(id)
            .get(5, TimeUnit.SECONDS);

        Assert.assertTrue(http.urls.isEmpty());
        Assert.assertNull(accounts.findById(id));
    }

    @Test
    public void removingOwnSessionInvalidatesIt() throws Exception {
        long id = accounts.create(account("own-client"));

        manager.removeAccount(id)
            .get(5, TimeUnit.SECONDS);

        Assert.assertEquals(Arrays.asList(AUTH + "/invalidate"), http.urls);
    }

    @Test
    public void closedRegistrationStillAllowsPasswordChanges() throws Exception {
        long id = accounts.create(account("own-client"));
        http.actions = AccountActionMetadata.encode(RegistrationPolicy.CLOSED);
        http.actions.addProperty("deleteAccount", false);

        Assert.assertFalse(
            manager.probeSupportsWawelRegister("Alpha")
                .get(5, TimeUnit.SECONDS));
        rejected(manager.register("Alpha", "Profile", "test", null));
        rejected(manager.deleteWawelAuthAccount(id, "test"));
        Assert.assertTrue(http.urls.isEmpty());
        manager.changePassword(id, "test", "changed")
            .get(5, TimeUnit.SECONDS);
        Assert.assertEquals(
            Arrays.asList(AUTH + "/validate", AUTH + "/refresh", "https://alpha.example/api/wawelauth/change-password"),
            http.urls);
    }

    @Test
    public void inviteIsRequiredBeforeSendingRegistrationAndPolicyIsRechecked() throws Exception {
        http.actions = AccountActionMetadata.encode(RegistrationPolicy.INVITE_ONLY);
        Assert.assertTrue(
            manager.probeAccountActions("Alpha")
                .get(5, TimeUnit.SECONDS)
                .requiresInvite());
        rejected(manager.register("Alpha", "Profile", "test", "  "));
        manager.register("Alpha", "Profile", "test", "invitation")
            .get(5, TimeUnit.SECONDS);
        http.actions = AccountActionMetadata.encode(RegistrationPolicy.CLOSED);
        rejected(manager.register("Alpha", "Profile", "test", "invitation"));
        Assert.assertEquals(Collections.singletonList("https://alpha.example/api/wawelauth/register"), http.urls);
    }

    @Test
    public void deleteOnlyProviderDoesNotOfferPasswordChanges() throws Exception {
        long id = accounts.create(account("own-client"));
        http.actions = AccountActionMetadata.encode(RegistrationPolicy.CLOSED);
        http.actions.addProperty("changePassword", false);
        rejected(manager.changePassword(id, "test", "changed"));
        Assert.assertTrue(http.urls.isEmpty());
        manager.deleteWawelAuthAccount(id, "test")
            .get(5, TimeUnit.SECONDS);
        Assert.assertNull(accounts.findById(id));
        Assert.assertEquals(
            Arrays.asList(AUTH + "/validate", AUTH + "/refresh", "https://alpha.example/api/wawelauth/delete-account"),
            http.urls);
    }

    @Test
    public void disabledProviderIsNeverProbedOrSubmitted() throws Exception {
        providers.provider.setApiRoot("https://ely.by/disabled");
        Assert.assertSame(
            AccountActions.DISABLED,
            manager.probeAccountActions("Alpha")
                .get(5, TimeUnit.SECONDS));
        rejected(manager.register("Alpha", "Profile", "test", null));
        Assert.assertEquals(0, http.probes);
        Assert.assertTrue(http.urls.isEmpty());
    }

    @Test
    public void failedDiscoveryCanBeRetried() throws Exception {
        Assert.assertSame(
            AccountActions.FAILED,
            manager.probeAccountActions("Alpha")
                .get(5, TimeUnit.SECONDS));
        http.actions = AccountActionMetadata.encode(RegistrationPolicy.OPEN);
        Assert.assertTrue(
            manager.probeAccountActions("Alpha")
                .get(5, TimeUnit.SECONDS)
                .canRegister());
        Assert.assertEquals(2, http.probes);
    }

    @Test
    public void textureActionsRecheckProfileRightsBeforeMutating() throws Exception {
        long id = accounts.create(account("own-client"));
        providers.provider.setSessionServerUrl("https://alpha.example/sessionserver");
        Assert.assertNull(manager.peekUploadSupport(id, "Alpha"));
        Assert.assertSame(
            TextureUploadSupport.SKIN_ONLY,
            manager.peekUploadSupport(id, BuiltinProviders.MOJANG_PROVIDER_NAME));
        Assert.assertSame(
            TextureUploadSupport.ALL,
            manager.peekUploadSupport(id, BuiltinProviders.OFFLINE_PROVIDER_NAME));
        Assert.assertEquals(0, http.probes);
        rejected(manager.deleteTexture(id, TextureType.CAPE));
        rejected(manager.uploadTexture(id, TextureType.CAPE, new File("unused"), false));
        rejected(manager.deleteTextures(id));
        Assert.assertTrue(http.urls.isEmpty());
        Assert.assertSame(TextureUploadSupport.SKIN_ONLY, manager.peekUploadSupport(id, "Alpha"));
        manager.deleteTexture(id, TextureType.SKIN)
            .get(5, TimeUnit.SECONDS);
        Assert.assertEquals(
            Arrays.asList(
                AUTH + "/validate",
                AUTH + "/refresh",
                "https://alpha.example/api/user/profile/aaaaaaaa111122223333bbbbbbbbbbbb/skin"),
            http.urls);
    }

    @Test
    public void passwordLoginPreservesDistinctProfilesAndPromotesOnlyAnUnboundRow() throws Exception {
        http.login = loginResponse();
        ClientAccount first = manager.authenticate("Alpha", "player", "fixture")
            .get(5, TimeUnit.SECONDS);
        Assert.assertNull(first.getProfileUuid());
        first.setCreatedAt(123L);
        JsonObject profile = new JsonParser().parse("{id:'aaaaaaaa111122223333bbbbbbbbbbbb',name:'One'}")
            .getAsJsonObject();
        http.login.add("selectedProfile", profile);
        ClientAccount bound = manager.authenticate("Alpha", "player", "fixture")
            .get(5, TimeUnit.SECONDS);
        Assert.assertEquals(first.getId(), bound.getId());
        Assert.assertEquals(123L, bound.getCreatedAt());
        Assert.assertEquals("user", bound.getUserUuid());
        Assert.assertEquals("[]", bound.getUserPropertiesJson());
        Assert.assertEquals(0L, bound.getLastRefreshAttemptAt());
        profile.addProperty("name", "Two");
        profile.addProperty("id", "aaaaaaaa111122223333cccccccccccc");
        ClientAccount second = manager.authenticate("Alpha", "player", "fixture")
            .get(5, TimeUnit.SECONDS);
        Assert.assertEquals(2L, accounts.count());
        Assert.assertNotEquals(first.getId(), second.getId());
        Assert.assertEquals(
            "One",
            accounts.findById(first.getId())
                .getProfileName());
        Assert.assertEquals(AccountStatus.VALID, manager.getAccountStatus(second.getId()));
    }

    @Test
    public void availableProfileIsBoundBeforeSaving() throws Exception {
        http.login = loginResponse();
        http.login
            .add("availableProfiles", new JsonParser().parse("[{id:'aaaaaaaa111122223333bbbbbbbbbbbb',name:'One'}]"));
        ClientAccount bound = manager.authenticate("Alpha", "player", "fixture")
            .get(5, TimeUnit.SECONDS);
        Assert.assertEquals(Arrays.asList(AUTH + "/authenticate", AUTH + "/refresh"), http.urls);
        Assert.assertEquals("One", http.selectedName);
        Assert.assertEquals("One", bound.getProfileName());
        Assert.assertEquals("refreshed-token", bound.getAccessToken());
        Assert.assertEquals("own-client", bound.getClientToken());
        Assert.assertEquals(AccountStatus.VALID, bound.getStatus());
    }

    @Test
    public void loginResultResolvesOnlyWhileTheSavedRowStillBelongsToTheProvider() throws Exception {
        String offline = BuiltinProviders.OFFLINE_PROVIDER_NAME;
        providers.provider.setName(offline);
        AccountLogins logins = new AccountLogins(manager);
        long id = logins.authenticate(offline, "Player", "")
            .get(5, TimeUnit.SECONDS);
        Assert.assertEquals(
            "Player",
            logins.resolve(offline, id)
                .getProfileName());
        Assert.assertNull(logins.resolve("Alpha", id));
        accounts.delete(id);
        Assert.assertNull(logins.resolve(offline, id));
        Assert.assertTrue(http.urls.isEmpty());
    }

    @Test
    public void offlineSignInKeepsLocalTexturesWithoutNetworkRequests() throws Exception {
        String offline = BuiltinProviders.OFFLINE_PROVIDER_NAME;
        providers.provider.setName(offline);
        rejected(manager.authenticate(offline, "bad name", ""));
        ClientAccount first = manager.authenticate(offline, " Player ", "")
            .get(5, TimeUnit.SECONDS);
        first.setLocalSkinPath("skin.png");
        first.setLocalCapePath("cape.png");
        ClientAccount next = manager.authenticate(offline, "Player", "")
            .get(5, TimeUnit.SECONDS);
        Assert.assertEquals(first.getId(), next.getId());
        Assert.assertEquals("skin.png", next.getLocalSkinPath());
        Assert.assertEquals("cape.png", next.getLocalCapePath());
        Assert.assertEquals(
            AccountStatus.UNAUTHED,
            manager.refreshAccount(first.getId())
                .get(5, TimeUnit.SECONDS));
        Assert.assertEquals(AccountStatus.UNAUTHED, manager.getAccountStatus(next.getId()));
        Assert.assertFalse(next.ownsSession());
        Assert.assertTrue(http.urls.isEmpty());
    }

    @Test
    public void transientValidationFailureDoesNotRefreshAndRecoveryClearsFailureCount() throws Exception {
        ClientAccount stored = account("client");
        long id = accounts.create(stored);
        http.validationStatus = 503;
        Assert.assertEquals(
            AccountStatus.UNVERIFIED,
            manager.refreshAccount(id)
                .get(5, TimeUnit.SECONDS));
        Assert.assertEquals(Collections.singletonList(AUTH + "/validate"), http.urls);
        Assert.assertEquals(1, stored.getConsecutiveFailures());
        Assert.assertNotNull(stored.getLastError());
        http.validationStatus = 204;
        Assert.assertEquals(
            AccountStatus.VALID,
            manager.refreshAccount(id)
                .get(5, TimeUnit.SECONDS));
        Assert.assertEquals(0, stored.getConsecutiveFailures());
        Assert.assertNull(stored.getLastError());
        Assert.assertEquals(0L, stored.getTokenIssuedAt());
        Assert.assertTrue(stored.getLastValidatedAt() > 0);
    }

    @Test
    public void refreshDistinguishesTemporaryFailureFromExpiration() throws Exception {
        ClientAccount stored = account("client");
        long id = accounts.create(stored);
        http.refreshStatus = 500;
        Assert.assertEquals(
            AccountStatus.UNVERIFIED,
            manager.refreshAccount(id)
                .get(5, TimeUnit.SECONDS));
        http.refreshStatus = 401;
        Assert.assertEquals(
            AccountStatus.EXPIRED,
            manager.refreshAccount(id)
                .get(5, TimeUnit.SECONDS));
        Assert.assertEquals("launcher-token", stored.getAccessToken());
        Assert.assertEquals(1, stored.getConsecutiveFailures());
        Assert.assertEquals(AccountStatus.EXPIRED, manager.getAccountStatus(id));
    }

    private static final String TICKET = "12345678-1234-1234-1234-123456789abc";

    private static JsonObject challenge() {
        JsonObject response = new JsonObject();
        response.addProperty("issuer", "https://alpha.example");
        response.addProperty("wawelFactor", 1);
        response.addProperty("challenge", TICKET);
        return response;
    }

    private final class LoginView implements LoginFlow.View {

        final java.util.concurrent.BlockingQueue<Runnable> ui = new java.util.concurrent.LinkedBlockingQueue<>();
        final LoginFlow flow = new LoginFlow("Alpha", new AccountLogins(manager), ui::add, this, id -> saved = id);
        LoginFlow.Input input;
        Long saved;
        String status;

        public void prompt(String message, LoginFlow.Input next) {
            input = next;
        }

        public void text(String text, AccountForm.Tone tone) {
            status = text;
        }

        public void message(String key, AccountForm.Tone tone) {}

        public void deviceCode(String code) {}

        void next() throws Exception {
            Runnable event = ui.poll(5, TimeUnit.SECONDS);
            Assert.assertNotNull(status, event);
            event.run();
        }
    }

    @Test
    public void interactivePasswordWaitsForACompleteResponseBeforeSaving() throws Exception {
        http.login = challenge();
        LoginView view = new LoginView();
        view.flow.submit("Fixture", "example");
        view.next();
        Assert.assertNotNull(view.status, view.input);
        Assert.assertEquals(0, accounts.count());
        view.input.submit("007123");
        view.next();
        view.next();
        Assert.assertNotNull(view.status, view.saved);
        Assert.assertEquals(1, accounts.count());
        Assert.assertEquals(Arrays.asList(AUTH + "/authenticate", AUTH + "/factor/complete"), http.urls);
    }

    @Test
    public void closingBeforeThePromptArrivesCancelsTheAttempt() throws Exception {
        http.login = challenge();
        LoginView view = new LoginView();
        view.flow.submit("Fixture", "example");
        view.flow.close();
        view.next();
        manager.schedule(() -> null)
            .get(5, TimeUnit.SECONDS);
        Assert.assertEquals(Arrays.asList(AUTH + "/authenticate", AUTH + "/factor/cancel"), http.urls);
        Assert.assertEquals(0, accounts.count());
    }

    @Test
    public void promptIsBoundToTheOriginalApiRoot() throws Exception {
        http.login = challenge();
        LoginView view = new LoginView();
        view.flow.submit("Fixture", "example");
        view.next();
        Assert.assertNotNull(view.status, view.input);
        providers.provider.setApiRoot("https://alpha.example/new");
        providers.provider.setAuthServerUrl("https://alpha.example/new/authserver");
        view.input.submit("007123");
        view.next();
        Assert.assertTrue(view.flow.ready());
        Assert.assertEquals(Collections.singletonList(AUTH + "/authenticate"), http.urls);
        Assert.assertEquals(0, accounts.count());
    }

    @Test
    public void mismatchedChallengeOrPlainHttpCannotStartVerification() throws Exception {
        ClientProvider provider = providers.provider;
        JsonObject pending = challenge();
        pending.addProperty("issuer", "https://other.example");
        Assert.assertThrows(IOException.class, () -> FactorClient.ticket(provider, pending));
        provider.setApiRoot("http://alpha.example");
        provider.setAuthServerUrl("http://alpha.example/authserver");
        Assert.assertNull(FactorClient.issuer(provider));
        Assert.assertThrows(IOException.class, () -> FactorClient.ticket(provider, challenge()));
        Assert.assertThrows(
            IOException.class,
            () -> new YggdrasilHttpClient().postJson(provider, provider.authUrl("/factor/complete"), challenge()));
    }

    private static JsonArray recoveryCodes() {
        JsonArray codes = new JsonArray();
        for (int i = 0; i < 8; i++) codes.add(new JsonPrimitive("Fixture_0123456789-ab" + i));
        return codes;
    }

    @Test
    public void recoveryCodesPreserveOrderAndRejectExtraLines() throws Exception {
        JsonArray codes = recoveryCodes();
        String[] result = FactorClient.recoveryCodes(codes);
        Assert.assertEquals("Fixture_0123456789-ab0", result[0]);
        Assert.assertEquals("Fixture_0123456789-ab7", result[7]);
        codes.add(new JsonPrimitive("Fixture_0123456789-ab8"));
        Assert.assertThrows(IOException.class, () -> FactorClient.recoveryCodes(codes));
        JsonArray multiline = new JsonArray();
        for (String code : result) multiline.add(new JsonPrimitive(code.replace('_', '\n')));
        Assert.assertThrows(IOException.class, () -> FactorClient.recoveryCodes(multiline));
    }

    @Test
    public void setupIsTransientAndMarksTheSavedSessionExpired() throws Exception {
        long id = accounts.create(account("own-client"));
        http.validationStatus = 204;
        http.actions = AccountActionMetadata.encode(RegistrationPolicy.CLOSED);
        http.factors = true;
        FactorClient client = manager.factors(accounts.findById(id));
        Assert.assertFalse(
            client.enabled()
                .get(5, TimeUnit.SECONDS));
        FactorClient.Setup setup = client.enroll("example")
            .get(5, TimeUnit.SECONDS);
        Assert.assertEquals("Fixture", setup.username);
        Assert.assertEquals(32, setup.key.length());
        Assert.assertEquals(
            "launcher-token",
            accounts.findById(id)
                .getAccessToken());
        Assert.assertEquals(
            8,
            client.confirm("007123")
                .get(5, TimeUnit.SECONDS).length);
        Assert.assertEquals(
            "",
            accounts.findById(id)
                .getAccessToken());
        Assert.assertEquals(AccountStatus.EXPIRED, manager.getAccountStatus(id));
        Assert.assertEquals(1, accounts.count());
    }

    private FactorFlow factorForm(boolean enabled) {
        long id = accounts.create(account("own-client"));
        http.validationStatus = 204;
        http.actions = AccountActionMetadata.encode(RegistrationPolicy.CLOSED);
        http.factors = true;
        http.factorEnabled = enabled;
        FactorFlow flow = new FactorFlow(manager.factors(accounts.findById(id)));
        flow.open();
        return flow;
    }

    private void advance(FactorFlow form, Stage expected) throws Exception {
        // Drain the single account worker before advancing the UI.
        manager.schedule(() -> null)
            .get(5, TimeUnit.SECONDS);
        Assert.assertTrue(form.tick());
        Assert.assertEquals(expected, form.stage());
        Assert.assertFalse(form.busy());
        Assert.assertFalse(form.tick());
    }

    private void advance(FactorPopup popup) throws Exception {
        manager.schedule(() -> null)
            .get(5, TimeUnit.SECONDS);
        popup.tick();
    }

    @Test
    public void recoveryLoginOffersPasswordOnlyReplacementOnSharedPopup() throws Exception {
        http.remaining = 0;
        http.recentRecovery = true;
        FactorFlow flow = factorForm(true);
        FakeFormHost host = new FakeFormHost();
        FactorPopup popup = new FactorPopup(host, "Fixture", flow, () -> host.events.add("back"));
        host.bind(popup);
        advance(popup);
        Assert.assertEquals(Stage.MANAGE, flow.stage());
        Assert.assertEquals(0, flow.remaining());
        Assert.assertEquals(4, popup.controls.size());
        popup.controls.get(0).press.run();
        Assert.assertEquals(Stage.REPLACE, flow.stage());
        Assert.assertEquals(1, popup.fields.size());
        host.focused.set("example");
        popup.submit();
        advance(popup);
        Assert.assertEquals(Stage.VERIFY, flow.stage());
        Assert.assertTrue(http.urls.contains(AUTH + "/factor/replace"));
        popup.close();
    }

    @Test
    public void newCodesRequireBothFieldsAndExplicitSave() throws Exception {
        http.remaining = 3;
        FactorFlow flow = factorForm(true);
        advance(flow, Stage.MANAGE);
        flow.choose(Stage.REGENERATE);
        Assert.assertFalse(flow.canSubmit("example", ""));
        flow.submit("example", "123456");
        advance(flow, Stage.RECOVERY);
        Assert.assertFalse(flow.canClose());
        Assert.assertEquals(8, flow.codeCount());
        flow.close();
    }

    @Test
    public void factorPopupPreservesSetupOnResizeAndRequiresExplicitSave() throws Exception {
        FakeFormHost host = new FakeFormHost();
        FactorFlow flow = factorForm(false);
        FactorPopup popup = new FactorPopup(host, "Fixture", flow, () -> host.events.add("back"));
        host.bind(popup);
        advance(popup);
        Assert.assertEquals(1, Collections.frequency(http.urls, AUTH + "/factor/status"));
        Assert.assertNull(popup.controls.get(1).press);
        host.focused.set("example");
        popup.tick();
        popup.controls.get(1).press.run();
        popup.close();
        Assert.assertTrue(host.events.isEmpty());
        advance(popup);
        Assert.assertEquals(Stage.VERIFY, flow.stage());
        host.focused.set("007");
        popup.init(320, 150, () -> host.focused = popup.takeFocus());
        Assert.assertEquals("007", host.focused.value());
        host.bind(popup);
        Assert.assertTrue(host.events.isEmpty());
        host.clipboardAvailable = false;
        popup.controls.get(1).press.run();
        Assert.assertTrue(host.events.isEmpty());
        host.clipboardAvailable = true;
        popup.controls.get(1).press.run();
        Assert.assertEquals(Arrays.asList("copy " + flow.key()), host.events);
        Assert.assertSame(popup.fields.get(0), host.focused);
        host.focused.set("007123");
        popup.submit();
        advance(popup);
        Assert.assertEquals(Stage.RECOVERY, flow.stage());
        Assert.assertTrue(popup.fields.isEmpty());
        popup.close();
        popup.submit();
        host.bind(popup);
        Assert.assertEquals(1, host.events.size());
        Assert.assertEquals(8, flow.codeCount());
        popup.controls.get(0).press.run();
        Assert.assertEquals("copy " + flow.copyValue(), host.events.get(1));
        popup.controls.get(1).press.run();
        Assert.assertEquals("back", host.events.get(2));
        Assert.assertEquals(0, flow.codeCount());
        Assert.assertNull(flow.copyValue());
    }

    @Test
    public void factorPopupAdvancesToProofAndClearsFieldsOnRemoval() throws Exception {
        FakeFormHost host = new FakeFormHost();
        FactorFlow flow = factorForm(true);
        FactorPopup popup = new FactorPopup(host, "Fixture", flow, () -> host.events.add("back"));
        host.bind(popup);
        advance(popup);
        Assert.assertEquals(Stage.ON, flow.stage());
        host.focused.set("example");
        popup.submit();
        Assert.assertSame(popup.fields.get(1), host.focused);
        Assert.assertNull(popup.controls.get(1).press);
        host.focused.set("007123");
        popup.tick();
        popup.controls.get(1).press.run();
        popup.submit();
        for (FormPopup.Field field : popup.fields) Assert.assertEquals("", field.value());
        advance(popup);
        Assert.assertEquals(Stage.REMOVED, flow.stage());
        Assert.assertEquals(1, Collections.frequency(http.urls, AUTH + "/factor/disable"));
        Assert.assertTrue(popup.fields.isEmpty());
        popup.close();
        Assert.assertEquals(Arrays.asList("back"), host.events);
    }

    @Test
    public void factorEnrollmentRequiresExplicitAcknowledgementAndDiscardsCodesOnClose() throws Exception {
        FactorFlow form = factorForm(false);
        advance(form, Stage.OFF);
        Assert.assertFalse(form.canSubmit("", ""));
        Assert.assertNull(form.copyValue());
        form.submit("example", "");
        Assert.assertFalse(form.canClose());
        form.submit("duplicate", "");
        advance(form, Stage.VERIFY);
        Assert.assertEquals(1, Collections.frequency(http.urls, AUTH + "/factor/enroll"));
        Assert.assertEquals("ABCDEFGHIJKLMNOPQRSTUVWXYZ234567", form.copyValue());
        Assert.assertTrue(form.qrSize(112) > 0);
        Assert.assertEquals(0, form.qrSize(10));
        form.submit("", "000000");
        advance(form, Stage.VERIFY);
        Assert.assertFalse(
            form.error()
                .isEmpty());
        Assert.assertEquals(form.key(), form.copyValue());
        form.submit("", "007123");
        Assert.assertNull(form.copyValue());
        advance(form, Stage.RECOVERY);
        Assert.assertTrue(
            form.error()
                .isEmpty());
        Assert.assertFalse(form.canClose());
        Assert.assertNull(form.key());
        Assert.assertEquals(0, form.qrSize(112));
        Assert.assertEquals(8, form.codeCount());
        Assert.assertEquals(String.join("\n", FactorClient.recoveryCodes(recoveryCodes())), form.copyValue());
        form.close();
        Assert.assertNull(form.copyValue());
        Assert.assertEquals(0, form.codeCount());
    }

    @Test
    public void disablingRequiresBothFieldsAndNeverDisplaysRecoveryCodes() throws Exception {
        FactorFlow form = factorForm(true);
        advance(form, Stage.ON);
        Assert.assertFalse(form.canSubmit("example", " "));
        Assert.assertFalse(form.canSubmit("", "007123"));
        form.submit("example", "007123");
        advance(form, Stage.REMOVED);
        Assert.assertTrue(form.canClose());
        Assert.assertNull(form.copyValue());
        Assert.assertEquals(0, form.codeCount());
        form.close();
    }

    @Test
    public void closingDuringStatusCheckDropsItsResult() throws Exception {
        FactorFlow form = factorForm(false);
        Assert.assertTrue(form.canClose());
        form.close();
        manager.schedule(() -> null)
            .get(5, TimeUnit.SECONDS);
        Assert.assertFalse(form.tick());
        Assert.assertFalse(form.canSubmit("example", ""));
        Assert.assertEquals(Stage.CHECK, form.stage());
    }

    private static JsonObject loginResponse() {
        return new JsonParser().parse("{accessToken:'fixture',clientToken:'client',user:{id:'user',properties:[]}}")
            .getAsJsonObject();
    }

    @Test
    public void builtInSignInChoicesAndUnsupportedRequestsAgree() throws Exception {
        Assert.assertEquals(EnumSet.of(LoginMethod.PASSWORD), manager.loginMethods("Alpha"));
        Assert.assertEquals(
            EnumSet.of(LoginMethod.OFFLINE),
            manager.loginMethods(BuiltinProviders.OFFLINE_PROVIDER_NAME));
        Assert.assertEquals(
            EnumSet.of(LoginMethod.MICROSOFT),
            manager.loginMethods(BuiltinProviders.MOJANG_PROVIDER_NAME));
        for (String name : Arrays
            .asList(BuiltinProviders.ELY_BY_PROVIDER_NAME, BuiltinProviders.LITTLESKIN_PROVIDER_NAME)) {
            Assert.assertEquals(EnumSet.of(LoginMethod.PASSWORD, LoginMethod.OAUTH), manager.loginMethods(name));
        }
        rejected(manager.authenticateMicrosoft("Alpha", null));
        rejected(manager.authenticateOAuth("Alpha", null, null));
        providers.provider.setName(BuiltinProviders.MOJANG_PROVIDER_NAME);
        rejected(manager.authenticate(BuiltinProviders.MOJANG_PROVIDER_NAME, "player", "fixture"));
        Assert.assertTrue(http.urls.isEmpty());
        Assert.assertEquals(0, accounts.count());
    }

    @Test
    public void microsoftLoginRefreshAndLauncherOwnership() throws Exception {
        String name = BuiltinProviders.MOJANG_PROVIDER_NAME;
        providers.provider.setName(name);
        FixtureMicrosoft microsoft = new FixtureMicrosoft();
        AccountManager client = new AccountManager(accounts, providers, http, microsoft, ignored -> null);
        try {
            List<String> progress = new ArrayList<>();
            ClientAccount first = client.authenticateMicrosoft(name, progress::add)
                .get(5, TimeUnit.SECONDS);
            Assert.assertEquals(Collections.singletonList("started"), progress);
            Assert.assertEquals(first.getLastValidatedAt(), first.getLastRefreshAttemptAt());
            Assert.assertNull(first.getClientToken());
            first.setCreatedAt(123L);
            ClientAccount account = client.authenticateMicrosoft(name, null)
                .get(5, TimeUnit.SECONDS);
            Assert.assertEquals(first.getId(), account.getId());
            Assert.assertEquals(123L, account.getCreatedAt());
            long id = account.getId();
            Assert.assertEquals(
                AccountStatus.VALID,
                client.refreshAccount(id)
                    .get(5, TimeUnit.SECONDS));
            Assert.assertEquals("Renamed", account.getProfileName());
            microsoft.status = 503;
            Assert.assertEquals(
                AccountStatus.UNVERIFIED,
                client.refreshAccount(id)
                    .get(5, TimeUnit.SECONDS));
            Assert.assertEquals(0, microsoft.renewals);
            microsoft.status = 401;
            Assert.assertEquals(
                AccountStatus.REFRESHED,
                client.refreshAccount(id)
                    .get(5, TimeUnit.SECONDS));
            Assert.assertEquals("new-mc", account.getAccessToken());
            Assert.assertEquals("new-refresh", account.getRefreshToken());
            Assert.assertEquals(0, account.getConsecutiveFailures());
            account.setRefreshToken(null);
            Assert.assertEquals(
                AccountStatus.EXPIRED,
                client.refreshAccount(id)
                    .get(5, TimeUnit.SECONDS));
            Assert.assertEquals(1, microsoft.renewals);
            Assert.assertTrue(http.urls.isEmpty());
        } finally {
            client.shutdown();
        }
    }

    @Test
    public void sameProviderCanSwitchLoginMethodWithoutChangingTheAccountBinding() throws Exception {
        FixtureDevice device = new FixtureDevice();
        AccountManager client = new AccountManager(accounts, providers, http, new FixtureMicrosoft(), name -> device);
        try {
            List<String> codes = new ArrayList<>();
            ClientAccount oauth = client.authenticateOAuth("Alpha", "Profile", null, codes::add)
                .get(5, TimeUnit.SECONDS);
            Assert.assertEquals(Collections.singletonList("fixture-code"), codes);
            long id = oauth.getId();
            Assert.assertEquals("fixture-client", oauth.getClientToken());
            Assert.assertEquals("aaaaaaaa111122223333bbbbbbbbbbbb", oauth.getUserUuid());
            Assert.assertEquals(
                AccountStatus.REFRESHED,
                client.refreshAccount(id)
                    .get(5, TimeUnit.SECONDS));
            Assert.assertEquals(Collections.singletonList(AUTH + "/validate"), http.urls);
            Assert.assertEquals("next-client", oauth.getClientToken());
            Assert.assertEquals("next-refresh", oauth.getRefreshToken());
            device.profileValidation = true;
            Assert.assertEquals(
                AccountStatus.VALID,
                client.refreshAccount(id)
                    .get(5, TimeUnit.SECONDS));
            Assert.assertEquals("Renamed", oauth.getProfileName());
            Assert.assertEquals(1, http.urls.size());
            http.login = loginResponse();
            http.login.add(
                "selectedProfile",
                new JsonParser().parse("{id:'aaaaaaaa111122223333bbbbbbbbbbbb',name:'Profile'}"));
            ClientAccount password = client.authenticate("Alpha", "Profile", "fixture")
                .get(5, TimeUnit.SECONDS);
            Assert.assertEquals(id, password.getId());
            Assert.assertNull(password.getRefreshToken());
            Assert.assertEquals(
                AccountStatus.REFRESHED,
                client.refreshAccount(id)
                    .get(5, TimeUnit.SECONDS));
            Assert.assertEquals(AUTH + "/refresh", http.urls.get(http.urls.size() - 1));
            ClientAccount again = client.authenticateOAuth("Alpha", "Profile", null)
                .get(5, TimeUnit.SECONDS);
            Assert.assertEquals(id, again.getId());
            Assert.assertEquals(oauth.getCreatedAt(), again.getCreatedAt());
            Assert.assertEquals("fixture-refresh", again.getRefreshToken());
            Assert.assertEquals(AccountStatus.VALID, client.getAccountStatus(id));
            Assert.assertEquals(1, accounts.count());
        } finally {
            client.shutdown();
        }
    }

    @Test
    public void refreshUsesTheWholeRowFromInsideTheLockAfterAnotherSignIn() throws Exception {
        FixtureDevice device = new FixtureDevice();
        AccountManager client = new AccountManager(accounts, providers, http, new FixtureMicrosoft(), name -> device);
        try {
            ClientAccount stale = account("old-client");
            stale.setUserUuid("old-user");
            stale.setUserPropertiesJson("[]");
            long id = accounts.create(stale);
            ClientAccount current = client.authenticateOAuth("Alpha", "Profile", null)
                .get(5, TimeUnit.SECONDS);
            Assert.assertEquals(id, current.getId());
            // The scheduler read the previous row before the interactive login finished.
            accounts.nextRead = stale;
            http.actions = AccountActionMetadata.encode(RegistrationPolicy.CLOSED);
            client.changePassword(id, "fixture", "changed")
                .get(5, TimeUnit.SECONDS);
            ClientAccount saved = accounts.findById(id);
            Assert.assertEquals("aaaaaaaa111122223333bbbbbbbbbbbb", saved.getUserUuid());
            Assert.assertNull(saved.getUserPropertiesJson());
            Assert.assertEquals("next-refresh", saved.getRefreshToken());
            Assert.assertEquals(
                Arrays.asList(AUTH + "/validate", "https://alpha.example/api/wawelauth/change-password"),
                http.urls);
        } finally {
            client.shutdown();
        }
    }

    @Rule
    public final TemporaryFolder directory = new TemporaryFolder();

    @Test
    public void sameProfileOnTwoProvidersKeepsItsOwnLoginMethodAcrossRestart() throws Exception {
        File database = directory.newFile("accounts.sqlite");
        FixtureDevice device = new FixtureDevice();
        ClientDatabase db = new ClientDatabase(database);
        db.initialize();
        SqliteClientProviderDAO storedProviders = new SqliteClientProviderDAO(db);
        SqliteClientAccountDAO storedAccounts = new SqliteClientAccountDAO(db);
        AccountManager first = new AccountManager(
            storedAccounts,
            storedProviders,
            http,
            new FixtureMicrosoft(),
            name -> device);
        long alpha;
        long beta;
        try {
            for (String name : Arrays.asList("Alpha", "Beta")) {
                ClientProvider provider = new ClientProvider();
                provider.setName(name);
                provider.setType(ProviderType.CUSTOM);
                provider.setApiRoot("https://example.invalid/" + name);
                provider.setSessionServerUrl(provider.getApiRoot() + "/sessionserver");
                provider.setAuthServerUrl(provider.getApiRoot() + "/authserver");
                storedProviders.create(provider);
            }
            http.login = loginResponse();
            http.login.add(
                "selectedProfile",
                new JsonParser().parse("{id:'aaaaaaaa111122223333bbbbbbbbbbbb',name:'Profile'}"));
            alpha = first.authenticate("Alpha", "Profile", "fixture")
                .get(5, TimeUnit.SECONDS)
                .getId();
            beta = first.authenticateOAuth("Beta", "Profile", null)
                .get(5, TimeUnit.SECONDS)
                .getId();
            Assert.assertNotEquals(alpha, beta);
        } finally {
            first.shutdown();
            db.close();
        }

        db = new ClientDatabase(database);
        db.initialize();
        storedAccounts = new SqliteClientAccountDAO(db);
        AccountManager second = new AccountManager(
            storedAccounts,
            new SqliteClientProviderDAO(db),
            http,
            new FixtureMicrosoft(),
            name -> device);
        try {
            http.urls.clear();
            device.profileValidation = true;
            Assert.assertEquals(
                AccountStatus.VALID,
                second.refreshAccount(beta)
                    .get(5, TimeUnit.SECONDS));
            Assert.assertEquals(
                AccountStatus.REFRESHED,
                second.refreshAccount(alpha)
                    .get(5, TimeUnit.SECONDS));
            Assert.assertEquals(
                Arrays.asList(
                    "https://example.invalid/Alpha/authserver/validate",
                    "https://example.invalid/Alpha/authserver/refresh"),
                http.urls);
            Assert.assertEquals(
                "Profile",
                storedAccounts.findById(alpha)
                    .getProfileName());
            Assert.assertEquals(
                "Renamed",
                storedAccounts.findById(beta)
                    .getProfileName());
            Assert.assertEquals(2L, storedAccounts.count());
        } finally {
            second.shutdown();
            db.close();
        }
    }

    private static final UUID PROFILE = UUID.fromString("aaaaaaaa-1111-2222-3333-bbbbbbbbbbbb");

    private static final class FixtureMicrosoft extends MicrosoftOAuthClient {

        int status = 200;
        int renewals;

        @Override
        public LoginResult loginInteractive(ClientProvider provider, Consumer<String> statusSink) {
            statusSink.accept("started");
            return new LoginResult("Profile", PROFILE, "mc", "refresh");
        }

        @Override
        public MinecraftProfile fetchMinecraftProfile(String token, ClientProvider provider) throws IOException {
            if (status != 200) throw new HttpStatusException(status, "fixture");
            return new MinecraftProfile("Renamed", PROFILE);
        }

        @Override
        public LoginResult refreshFromToken(String token, ClientProvider provider, Consumer<String> statusSink) {
            renewals++;
            return new LoginResult("Profile", PROFILE, "new-mc", "new-refresh");
        }
    }

    private static final class FixtureDevice implements DeviceOAuthClient {

        boolean profileValidation;

        @Override
        public ProviderOAuthClient.LoginResult loginInteractive(ClientProvider provider, String hint,
            Consumer<String> status, Consumer<String> deviceCode) {
            deviceCode.accept("fixture-code");
            return new ProviderOAuthClient.LoginResult(
                hint,
                PROFILE,
                "fixture-token",
                "fixture-refresh",
                "fixture-client");
        }

        @Override
        public ProviderOAuthClient.LoginResult refreshFromToken(String token, ClientProvider provider, UUID uuid,
            String name, String current, Consumer<String> status) {
            return new ProviderOAuthClient.LoginResult(name, uuid, "next-token", "next-refresh", "next-client");
        }

        @Override
        public boolean supportsProfileValidation() {
            return profileValidation;
        }

        @Override
        public ProviderOAuthClient.MinecraftProfile fetchProfile(String token, ClientProvider provider) {
            return new ProviderOAuthClient.MinecraftProfile("Renamed", PROFILE);
        }
    }

    private static void rejected(CompletableFuture<?> future) throws Exception {
        try {
            future.get(5, TimeUnit.SECONDS);
            Assert.fail("Expected unavailable action");
        } catch (ExecutionException rejected) {
            Assert.assertTrue(rejected.getCause() instanceof IllegalArgumentException);
        }
    }

    private static ClientAccount account(String clientToken) {
        ClientAccount account = new ClientAccount();
        account.setProviderName("Alpha");
        account.setUserUuid("aaaaaaaa111122223333bbbbbbbbbbbb");
        account.setProfileUuid(UUID.fromString("aaaaaaaa-1111-2222-3333-bbbbbbbbbbbb"));
        account.setProfileName("Profile");
        account.setAccessToken("launcher-token");
        account.setClientToken(clientToken);
        account.setStatus(AccountStatus.VALID);
        return account;
    }

    /** Rejects every token on /validate and hands out a new one on /refresh. */
    private static final class RecordingHttpClient extends YggdrasilHttpClient {

        private final List<String> urls = new ArrayList<>();
        private JsonObject actions;
        private int probes;
        private boolean factors, factorEnabled, recentRecovery;
        private int remaining = -1;
        private String client;
        private int validationStatus = 403;
        private int refreshStatus = 200;
        private JsonObject login;
        private String selectedName;

        @Override
        public JsonObject getJson(ClientProvider provider, String url) throws IOException {
            probes++;
            if (url.contains("/session/minecraft/profile/")) {
                return new JsonParser().parse("{properties:[{name:'uploadableTextures',value:'skin'}]}")
                    .getAsJsonObject();
            }
            if (actions == null) throw new IOException("Fixture unavailable");
            JsonObject root = new JsonObject();
            JsonObject meta = new JsonObject();
            JsonObject extension = new JsonObject();
            extension.add("accountActions", actions);
            if (factors) extension.addProperty("factorVersion", 1);
            meta.add("wawelauth", extension);
            root.add("meta", meta);
            return root;
        }

        @Override
        public JsonObject deleteWithAuth(ClientProvider provider, String url, String token) {
            urls.add(url);
            return null;
        }

        @Override
        public JsonObject postJson(ClientProvider provider, String url, JsonObject body)
            throws YggdrasilRequestException {
            urls.add(url);
            if (url.endsWith("/authenticate")) {
                if (body.has("wawelFactor")) client = body.get("clientToken")
                    .getAsString();
                return login;
            }
            if (url.endsWith("/factor/complete") || url.endsWith("/factor/cancel")) {
                Assert.assertNotNull(client);
                Assert.assertEquals(
                    client,
                    body.get("clientToken")
                        .getAsString());
                Assert.assertEquals(
                    TICKET,
                    body.get("challenge")
                        .getAsString());
                Assert.assertFalse(body.has("password"));
                if (url.endsWith("/factor/cancel")) return null;
                Assert.assertEquals(
                    "007123",
                    body.get("code")
                        .getAsString());
                JsonObject response = loginResponse();
                response.addProperty("clientToken", client);
                return response;
            }
            if (url.endsWith("/factor/status")) {
                JsonObject status = new JsonObject();
                status.addProperty("enabled", factorEnabled);
                if (remaining >= 0) {
                    status.addProperty("remaining", remaining);
                    status.addProperty("recentRecovery", recentRecovery);
                }
                return status;
            }
            if (url.endsWith("/factor/regenerate")) {
                Assert.assertTrue(body.has("currentPassword") && body.has("code"));
                JsonObject result = new JsonObject();
                result.add("recoveryCodes", recoveryCodes());
                return result;
            }
            if (url.endsWith("/factor/enroll") || url.endsWith("/factor/replace")) {
                if (url.endsWith("/factor/replace")) Assert.assertFalse(body.has("code"));
                JsonObject result = challenge();
                result.addProperty("username", "Fixture");
                result.addProperty("secret", "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567");
                return result;
            }
            if (url.endsWith("/factor/confirm")) {
                if ("000000".equals(
                    body.get("code")
                        .getAsString()))
                    throw new YggdrasilRequestException(403, "Fixture", "Try again.");
                Assert.assertFalse(body.has("currentPassword"));
                Assert.assertEquals(
                    TICKET,
                    body.get("challenge")
                        .getAsString());
                JsonObject result = new JsonObject();
                result.add("recoveryCodes", recoveryCodes());
                return result;
            }
            if (url.endsWith("/validate")) {
                if (validationStatus == 204) return null;
                throw new YggdrasilRequestException(validationStatus, "Fixture", "Validation failed.");
            }
            if (url.endsWith("/refresh")) {
                if (refreshStatus != 200)
                    throw new YggdrasilRequestException(refreshStatus, "Fixture", "Refresh failed.");
                if (body.has("selectedProfile")) selectedName = body.getAsJsonObject("selectedProfile")
                    .get("name")
                    .getAsString();
                JsonObject response = new JsonObject();
                response.addProperty("accessToken", "refreshed-token");
                response.addProperty("clientToken", "own-client");
                return response;
            }
            return null;
        }
    }

    private static final class SingleProviderDao implements ClientProviderDAO {

        private final ClientProvider provider = new ClientProvider();

        private SingleProviderDao() {
            provider.setName("Alpha");
            provider.setAuthServerUrl(AUTH);
            provider.setApiRoot("https://alpha.example");
        }

        @Override
        public ClientProvider findByName(String name) {
            return provider.getName()
                .equals(name) ? provider : null;
        }

        @Override
        public List<ClientProvider> listAll() {
            return Collections.singletonList(provider);
        }

        @Override
        public void create(ClientProvider provider) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void update(ClientProvider provider) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void rename(String oldName, String newName) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void delete(String name) {
            throw new UnsupportedOperationException();
        }

        @Override
        public long count() {
            return 1;
        }
    }

    private static final class InMemoryAccountDao implements ClientAccountDAO {

        private final Map<Long, ClientAccount> accounts = new LinkedHashMap<>();
        private long nextId = 1L;
        private ClientAccount nextRead;

        @Override
        public synchronized ClientAccount findById(long id) {
            if (nextRead != null && nextRead.getId() == id) {
                ClientAccount row = nextRead;
                nextRead = null;
                return row;
            }
            return accounts.get(id);
        }

        @Override
        public ClientAccount findByProviderAndUser(String providerName, String userUuid) {
            throw new UnsupportedOperationException();
        }

        @Override
        public synchronized ClientAccount findByProviderAndProfile(String providerName, UUID profileUuid) {
            for (ClientAccount account : findByProvider(providerName)) {
                if (profileUuid.equals(account.getProfileUuid())) return account;
            }
            return null;
        }

        @Override
        public synchronized ClientAccount findUnboundByProviderAndUser(String providerName, String userUuid) {
            for (ClientAccount account : findByProvider(providerName)) {
                if (account.getProfileUuid() == null && userUuid.equals(account.getUserUuid())) return account;
            }
            return null;
        }

        @Override
        public synchronized List<ClientAccount> findByProvider(String providerName) {
            List<ClientAccount> matches = new ArrayList<>();
            for (ClientAccount account : accounts.values()) {
                if (providerName.equals(account.getProviderName())) matches.add(account);
            }
            return matches;
        }

        @Override
        public synchronized List<ClientAccount> listAll() {
            return new ArrayList<>(accounts.values());
        }

        @Override
        public synchronized long create(ClientAccount account) {
            account.setId(nextId++);
            accounts.put(account.getId(), account);
            return account.getId();
        }

        @Override
        public synchronized void update(ClientAccount account) {
            accounts.put(account.getId(), account);
        }

        @Override
        public synchronized void delete(long id) {
            accounts.remove(id);
        }

        @Override
        public void deleteByProvider(String providerName) {
            throw new UnsupportedOperationException();
        }

        @Override
        public synchronized long count() {
            return accounts.size();
        }
    }
}
