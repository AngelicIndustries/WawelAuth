package industries.angelic.wawelauth.forge1201.client;

import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;

import com.google.gson.JsonObject;
import industries.angelic.wawelauth.wawelclient.oauth.DeviceAuthorization;
import org.junit.Test;

import static org.junit.Assert.*;

public class DeviceLoginTest {
    private final TrustedProvider provider = new TrustedProvider("My alias", "https://ACCOUNT.ELY.BY/api/authlib-injector/");

    @Test
    public void onlyTheConfiguredRootSelectsTheRegisteredApplication() {
        assertSame(DeviceAuthorization.Provider.ELY_BY, provider.browser());
        assertSame(DeviceAuthorization.Provider.LITTLE_SKIN,
            new TrustedProvider("Alias", "https://littleskin.cn/api/yggdrasil").browser());
        assertNull(new TrustedProvider("Ely.by", "https://example.org/api/authlib-injector").browser());
        assertNull(new TrustedProvider("LittleSkin", "https://littleskin.cn/api/other").browser());
        assertThrows(IllegalStateException.class, () -> ClientAccount.login(provider, "fixture", "fixture"));
    }

    private static JsonObject challenge() {
        var result = new JsonObject();
        result.addProperty("device_code", "fixture");
        result.addProperty("user_code", "123456");
        result.addProperty("verification_uri", "https://account.ely.by/verify");
        result.addProperty("interval", 1);
        return result;
    }

    @Test
    public void onlyRememberedLoginsRequestOfflineAccess() {
        for (boolean remember : new boolean[] {true, false}) {
            var calls = new AtomicInteger();
            var request = new DeviceLogin(provider, remember, (url, mime, body, bearer) -> {
                assertEquals(remember, body.contains("offline_access"));
                calls.incrementAndGet();
                return challenge();
            });
            request.start(code -> request.close(), Runnable::run);
            assertEquals(1, calls.get());
        }
    }

    @Test
    public void closingAtPromptStopsPollingAndClearsTheLink() {
        var calls = new AtomicInteger();
        var request = new DeviceLogin(provider, (url, mime, body, bearer) -> {
            calls.incrementAndGet();
            return challenge();
        });
        var completion = request.start(code -> {
            assertEquals("123456", code);
            assertNotNull(request.page());
            request.close();
        }, Runnable::run);
        assertTrue(completion.isCompletedExceptionally());
        assertEquals(1, calls.get());
        assertNull(request.page());
    }

    @Test
    public void aClosedScreenCannotStartANewGrant() {
        var request = new DeviceLogin(provider, (url, mime, body, bearer) -> {
            throw new AssertionError("unexpected request");
        });
        request.close();
        var failure = assertThrows(CompletionException.class, () -> request.start(code -> fail(), Runnable::run).join());
        assertTrue(failure.getCause() instanceof IllegalStateException);
    }

    @Test
    public void providerFailuresNeverReachTheScreenVerbatim() {
        var request = new DeviceLogin(provider, (url, mime, body, bearer) -> {
            throw new IllegalArgumentException("private response");
        });
        var failure = assertThrows(CompletionException.class, () -> request.start(code -> fail(), Runnable::run).join());
        assertEquals("Sign-in failed. Try again.", failure.getCause().getMessage());
        assertNull(request.page());
    }

    @Test
    public void signedInIdentityHasNoLauncherTokenAndKeepsItsIssuer() {
        var id = UUID.randomUUID();
        var result = new DeviceAuthorization.LoginResult("Player", id, "example", null, null);
        var account = ClientAccount.authorized(provider, result);
        assertEquals("https://account.ely.by/api/authlib-injector/sessionserver", account.issuer());
        assertEquals(id, account.identity().getProfileId());
        assertEquals("", account.identity().getAccessToken());
    }
}
