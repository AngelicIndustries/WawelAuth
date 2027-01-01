package industries.angelic.wawelauth.wawelclient;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.util.Base64;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.google.gson.JsonObject;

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
