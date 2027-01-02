package industries.angelic.wawelauth.wawelclient;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.google.gson.JsonObject;

import industries.angelic.wawelauth.client.gui.LocalAuthPopup;
import industries.angelic.wawelauth.client.gui.PopupView;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;

public class LocalProviderTrustTest {

    private static final String ROOT = "https://example.org/Auth";
    private static final String KEY = key();
    private static final String OTHER = key();

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();
    private AccountStore store;

    private static String key() {
        try {
            return Base64.getEncoder()
                .encodeToString(
                    KeyPairGenerator.getInstance("RSA")
                        .generateKeyPair()
                        .getPublic()
                        .getEncoded());
        } catch (GeneralSecurityException error) {
            throw new AssertionError(error);
        }
    }

    @Before
    public void open() {
        store = new AccountStore(temp.getRoot(), temp.getRoot(), ignored -> {});
    }

    @After
    public void close() {
        store.close();
    }

    private static JsonObject ping(String url, String key) {
        JsonObject data = new JsonObject();
        data.addProperty("localAuthSupported", true);
        data.addProperty("localAuthApiRoot", url);
        data.addProperty("localAuthPublicKeyFingerprint", ProviderRegistry.computeKeyFingerprint(key));
        data.addProperty("localAuthPublicKeyBase64", key);
        return data;
    }

    private static JsonObject metadata(String key) {
        JsonObject data = new JsonObject();
        data.addProperty("signaturePublickey", key);
        return data;
    }

    private LocalProviderTrust inspect(JsonObject data) {
        return LocalProviderTrust.inspect(store, ServerCapabilities.fromPayload(data, 0));
    }

    @Test
    public void requireReviewableHttpsAnnouncement() {
        for (String url : new String[] { "http://127.0.0.1/auth", ROOT + "/../different", ROOT + "?x", ROOT + "#y",
            "https://user@example.org", ROOT + "§c" }) Assert.assertNull(inspect(ping(url, KEY)));
        JsonObject data = ping(ROOT, KEY);
        data.addProperty("localAuthPublicKeyBase64", OTHER);
        Assert.assertNull(inspect(data));
        data.remove("localAuthPublicKeyBase64");
        Assert.assertNotNull(inspect(data));
        data.addProperty("localAuthSupported", false);
        Assert.assertNull(inspect(data));
    }

    @Test
    public void verifyBeforePersistingAndPinTextureKey() throws Exception {
        int original = store.registry.listProviders()
            .size();
        var offer = inspect(ping(ROOT + "/", KEY));
        Assert.assertNull(offer.known);
        Assert.assertThrows(IOException.class, () -> offer.verifyMetadata(store, metadata(OTHER)));
        Assert.assertThrows(
            IllegalStateException.class,
            () -> offer.verify(store, ServerCapabilities.fromPayload(ping(ROOT, OTHER), 1)));
        var draft = offer.verifyMetadata(store, metadata(KEY));
        Assert.assertEquals(
            original,
            store.registry.listProviders()
                .size());
        var target = draft.accept();
        Assert.assertEquals(ROOT, target.apiRoot());
        Assert.assertTrue(offer.current(store, target));
        Assert.assertNotNull(target.signatureKey(KEY));
        Assert.assertThrows(GeneralSecurityException.class, () -> target.signatureKey(OTHER));
        Assert.assertThrows(IllegalStateException.class, draft::accept);
        Assert.assertTrue(inspect(ping(ROOT, OTHER)).conflict);
        Assert.assertTrue(inspect(ping(ROOT.toLowerCase(), KEY)).conflict);
        Assert.assertEquals(
            original + 1,
            store.registry.listProviders()
                .size());
    }

    @Test
    public void cachedAnnouncementCanOnlyIdentifyAnExactExistingProvider() throws Exception {
        var cached = ServerCapabilities.persistedLocalAuth(ROOT, ProviderRegistry.computeKeyFingerprint(KEY), KEY);
        var offer = inspect(ping(ROOT, KEY));
        Assert.assertNull(LocalProviderTrust.inspect(store, null));
        Assert.assertNull(LocalProviderTrust.inspect(store, cached));
        Assert.assertNull(LocalProviderTrust.saved(store, cached));
        Assert.assertFalse(offer.stillOffered(store, cached));
        Assert.assertFalse(offer.stillOffered(store, ServerCapabilities.fromPayload(ping(ROOT, OTHER), 1)));
        var target = offer.verifyMetadata(store, metadata(KEY))
            .accept();
        Assert.assertEquals(
            target.name(),
            LocalProviderTrust.saved(store, cached)
                .name());
        Assert.assertNull(LocalProviderTrust.saved(store, ServerCapabilities.fromPayload(ping(ROOT, OTHER), 1)));
        Assert.assertNull(LocalProviderTrust.saved(store, ServerCapabilities.fromPayload(ping(ROOT + "/new", KEY), 1)));
        var changed = store.registry.getProvider(target.name());
        Assert.assertTrue(LocalProviderTrust.matchesSaved(store, cached, changed));
        changed.setAuthServerUrl("https://other.example.org/authserver");
        Assert.assertFalse(LocalProviderTrust.matchesSaved(store, cached, changed));
        store.providers.update(changed);
        Assert.assertNull(LocalProviderTrust.saved(store, cached));
    }

    @Test
    public void existingLoopbackFixtureSupportsLoginWithoutAllowingFirstUseTrust() {
        String root = "http://127.0.0.1:25565/auth";
        var live = ServerCapabilities.fromPayload(ping(root, KEY), 0);
        Assert.assertNull(LocalProviderTrust.inspect(store, live));
        Assert.assertNull(LocalProviderTrust.saved(store, live));
        var provider = ProviderRegistry.fromMetadata("Local", root, metadata(KEY));
        store.registry.persistProvider(provider);
        Assert.assertNull(LocalProviderTrust.inspect(store, live));
        Assert.assertEquals(
            "Local",
            LocalProviderTrust.saved(store, live)
                .name());
    }

    @Test
    public void reviewRequiresConsentAndCannotCommitAfterCancel() throws Exception {
        var offer = inspect(ping(ROOT, KEY));
        Review host = new Review();
        var popup = host.show(offer);
        Assert.assertEquals(0, host.requests);
        Assert.assertEquals(2, popup.controls.size());
        popup.controls.get(1).press.run();
        Assert.assertEquals(1, host.requests);
        Assert.assertEquals(PopupView.Style.DISABLED, popup.controls.get(1).style);
        popup.close();
        host.result.complete(offer.verifyMetadata(store, metadata(KEY)));
        Assert.assertNull(inspect(ping(ROOT, KEY)).known);
        Assert.assertNull(host.opened);
    }

    @Test
    public void trustFromManageResumesManagementWithoutStartingLogin() throws Exception {
        var offer = inspect(ping(ROOT, KEY));
        Review host = new Review();
        var popup = new LocalAuthPopup("example.org", offer, LocalAuthPopup.Action.REVIEW, host);
        popup.init(480, 270, () -> {});
        popup.controls.get(1).press.run();
        Assert.assertNull(host.opened);
        host.result.complete(offer.verifyMetadata(store, metadata(KEY)));
        Assert.assertEquals(LocalAuthPopup.Action.REVIEW, host.opened);
        var known = inspect(ping(ROOT, KEY)).known;
        Assert.assertEquals(
            known.name(),
            LocalProviderReferences.connectedProvider(store.registry.listProviders(), known.localFingerprint()));
        Assert.assertNull(LocalProviderReferences.connectedProvider(store.registry.listProviders(), null));
    }

    @Test
    public void reviewedLoginResumesAndConflictsOfferOnlyCancel() throws Exception {
        var offer = inspect(ping(ROOT, KEY));
        Review host = new Review();
        var popup = host.show(offer);
        popup.controls.get(1).press.run();
        host.result.complete(offer.verifyMetadata(store, metadata(KEY)));
        Assert.assertEquals(LocalAuthPopup.Action.LOGIN, host.opened);
        Assert.assertNotNull(inspect(ping(ROOT, KEY)).known);
        Review existing = new Review();
        var known = existing.show(inspect(ping(ROOT, KEY)));
        known.tick();
        known.tick();
        Assert.assertEquals(1, existing.requests);
        known.close();
        Review conflict = new Review();
        var blocked = conflict.show(inspect(ping(ROOT, OTHER)));
        Assert.assertEquals(1, blocked.controls.size());
        blocked.controls.get(0).press.run();
        Assert.assertFalse(conflict.active());
        Assert.assertEquals(0, conflict.requests);
    }

    private static final class Review implements LocalAuthPopup.Host {

        final CompletableFuture<LocalProviderTrust.Verified> result = new CompletableFuture<>();
        boolean active = true;
        int requests;
        LocalAuthPopup.Action opened;

        LocalAuthPopup show(LocalProviderTrust offer) {
            var popup = new LocalAuthPopup("example.org", offer, LocalAuthPopup.Action.LOGIN, this);
            popup.init(480, 270, () -> {});
            return popup;
        }

        @Override
        public void execute(Runnable task) {
            task.run();
        }

        @Override
        public List<String> wrap(String text, int width) {
            return Collections.singletonList(text);
        }

        @Override
        public void scaled(String text, int x, float y, float scale, int color) {}

        @Override
        public void copy(String fingerprint) {}

        @Override
        public boolean active() {
            return active;
        }

        @Override
        public CompletableFuture<LocalProviderTrust.Verified> verify() {
            requests++;
            return result;
        }

        @Override
        public TrustedProvider accept(LocalProviderTrust.Verified verified) {
            return verified.accept();
        }

        @Override
        public void open(LocalAuthPopup.Action action, TrustedProvider provider, AccountActions actions) {
            opened = action;
        }

        @Override
        public void cancel() {
            active = false;
        }
    }

    @Test
    public void concurrentManualAdditionWinsAndKeepsItsSettings() throws Exception {
        var data = ping(ROOT, KEY);
        var draft = inspect(data).verifyMetadata(store, metadata(KEY));
        var manual = ProviderRegistry.fromMetadata("My provider", ROOT, metadata(KEY));
        manual.setProxyHost("proxy.example.org");
        store.registry.persistProvider(manual);
        Assert.assertThrows(IllegalStateException.class, draft::accept);
        var known = inspect(data).verifyMetadata(store, metadata(KEY))
            .accept();
        Assert.assertEquals(manual.getName(), known.name());
        var current = store.registry.getProvider(known.name());
        Assert.assertTrue(current.isManualEntry());
        Assert.assertEquals("proxy.example.org", current.getProxyHost());
        current.setSessionServerUrl("https://other.example.org");
        store.providers.update(current);
        Assert.assertFalse(inspect(data).current(store, known));
        Assert.assertTrue(inspect(data).conflict);
    }
}
