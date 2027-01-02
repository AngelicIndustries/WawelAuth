package industries.angelic.wawelauth.forge1201.client;

import static org.junit.Assert.*;

import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;

import com.google.gson.JsonObject;
import industries.angelic.wawelauth.wawelclient.AccountSelection;
import industries.angelic.wawelauth.wawelclient.DeviceLogin;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import industries.angelic.wawelauth.wawelclient.oauth.DeviceAuthorization;
import org.junit.Test;

public class DeviceLoginTest {
    private final TrustedProvider provider = new TrustedProvider("My alias", "https://ACCOUNT.ELY.BY/api/authlib-injector/");

    @Test
    public void onlyTheConfiguredRootSelectsTheRegisteredApplication() {
        assertSame(DeviceAuthorization.Provider.ELY_BY, provider.browser());
        assertSame(DeviceAuthorization.Provider.LITTLE_SKIN,
            new TrustedProvider("Alias", "https://littleskin.cn/api/yggdrasil").browser());
        assertNull(new TrustedProvider("Ely.by", "https://example.org/api/authlib-injector").browser());
        assertNull(new TrustedProvider("LittleSkin", "https://littleskin.cn/api/other").browser());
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
    public void closingAtPromptStopsPollingAndClearsTheLink() {
        var calls = new AtomicInteger();
        var opened = new java.util.ArrayList<java.net.URI>();
        var request = new DeviceLogin(provider, opened::add, (url, mime, body, bearer) -> {
            calls.incrementAndGet();
            return challenge();
        });
        var completion = request.start(code -> {
            assertEquals("123456", code);
            assertEquals("account.ely.by", request.host());
            assertTrue(opened.isEmpty());
            request.open();
            request.open();
            request.close();
            request.open();
            assertEquals(2, opened.size());
            assertEquals(opened.get(0), opened.get(1));
            assertEquals("https://account.ely.by/verify", opened.get(0).toString());
        }, Runnable::run);
        assertTrue(completion.isCompletedExceptionally());
        assertEquals(1, calls.get());
        assertNull(request.host());
    }

    @Test
    public void aClosedScreenCannotStartANewGrant() {
        var request = new DeviceLogin(provider, page -> fail("unexpected browser launch"), (url, mime, body, bearer) -> {
            throw new AssertionError("unexpected request");
        });
        request.close();
        var failure = assertThrows(CompletionException.class, () -> request.start(code -> fail(), Runnable::run).join());
        assertTrue(failure.getCause() instanceof IllegalStateException);
    }

    @Test
    public void providerFailuresNeverReachTheScreenVerbatim() {
        var request = new DeviceLogin(provider, page -> fail("unexpected browser launch"), (url, mime, body, bearer) -> {
            throw new IllegalArgumentException("private response");
        });
        var failure = assertThrows(CompletionException.class, () -> request.start(code -> fail(), Runnable::run).join());
        assertEquals("Sign-in failed. Try again.", failure.getCause().getMessage());
        assertNull(request.host());
    }

    @Test
    public void signedInIdentityHasNoLauncherTokenAndKeepsItsIssuer() {
        var id = UUID.randomUUID();
        var account = new ClientAccount(new AccountSelection(1, id, "Player", provider), null);
        assertEquals("https://account.ely.by/api/authlib-injector/sessionserver", account.issuer());
        assertEquals(id, account.identity().getProfileId());
        assertEquals("", account.identity().getAccessToken());
    }
}
