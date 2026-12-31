package industries.angelic.wawelauth.wawelclient.oauth;

import static org.junit.Assert.*;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

import industries.angelic.wawelauth.wawelclient.oauth.DeviceAuthorization.Http;
import industries.angelic.wawelauth.wawelclient.oauth.DeviceAuthorization.HttpStatusException;
import industries.angelic.wawelauth.wawelclient.oauth.DeviceAuthorization.Provider;

public class DeviceAuthorizationTest {

    private static final String ID = "abcdef0123456789abcdef0123456789";
    private static final UUID UUID_ID = UUID.fromString("abcdef01-2345-6789-abcd-ef0123456789");

    private static final class Fixture extends DeviceAuthorization {

        final List<Long> delays = new ArrayList<>();

        Fixture(Provider service) {
            super(service);
        }

        @Override
        void pause(long nanos) {
            delays.add(TimeUnit.NANOSECONDS.toSeconds(nanos));
        }
    }

    private static JsonObject response(String... fields) {
        JsonObject result = new JsonObject();
        for (int i = 0; i < fields.length; i += 2) result.addProperty(fields[i], fields[i + 1]);
        return result;
    }

    private static JsonObject grant(String page) {
        return response(
            "device_code",
            "fixture+device",
            "user_code",
            "123456",
            "verification_uri",
            page,
            "expires_in",
            "120",
            "interval",
            "3");
    }

    @Test
    public void elyPollsAtTheRequestedIntervalAndUsesOnlyTheAuthorizedProfile() throws Exception {
        Fixture fixture = new Fixture(Provider.ELY_BY);
        AtomicInteger attempts = new AtomicInteger();
        Http http = (url, mime, body, token) -> {
            if (url.endsWith("/devicecode")) {
                assertTrue(body.contains("minecraft_server_session"));
                assertFalse(body.contains("offline_access"));
                return grant("https://account.ely.by/verify");
            }
            if (url.endsWith("/token")) {
                assertTrue(body.contains("device_code=fixture%2Bdevice"));
                assertFalse(body.contains("123456"));
                int poll = attempts.incrementAndGet();
                if (poll == 1) throw new HttpStatusException(400, "{\"error\":\"authorization_pending\"}");
                if (poll == 2) throw new HttpStatusException(400, "{\"error\":\"slow_down\"}");
                return response("access_token", "example");
            }
            assertEquals("https://account.ely.by/api/account/v1/info", url);
            assertEquals("example", token);
            assertNull(body);
            return response("username", "Player", "uuid", UUID_ID.toString());
        };
        DeviceAuthorization.Prompt prompt = fixture.begin(http, false);
        assertEquals("123456", prompt.userCode);
        DeviceAuthorization.LoginResult result = fixture.await(http, prompt, () -> false);
        assertEquals(Arrays.asList(3L, 3L, 8L), fixture.delays);
        assertEquals("Player", result.getProfileName());
        assertEquals(UUID_ID, result.getProfileUuid());
        assertEquals("example", result.getAccessToken());
    }

    @Test
    public void littleSkinExchangesOnlyTheSelectedCharacterAndPreservesLegacyRenewal() throws Exception {
        Fixture fixture = new Fixture(Provider.LITTLE_SKIN);
        String selected = "{\"selectedProfile\":{\"id\":\"" + ID + "\",\"name\":\"Chosen\"}}";
        String payload = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(selected.getBytes(StandardCharsets.UTF_8));
        JsonObject minecraft = response("accessToken", "game", "clientToken", "client");
        Http http = (url, mime, body, token) -> {
            if (url.endsWith("/device_code")) {
                assertTrue(body.contains("offline_access"));
                JsonObject response = grant("https://open.littleskin.cn/oauth/link");
                response
                    .addProperty("verification_uri_complete", "https://open.littleskin.cn/oauth/link?user_code=123456");
                return response;
            }
            if (url.endsWith("/token")) {
                if (body.contains("grant_type=refresh_token")) return response("access_token", "authorized");
                return response(
                    "access_token",
                    "authorized",
                    "refresh_token",
                    "renewal",
                    "id_token",
                    "x." + payload + ".fixture");
            }
            assertEquals("https://littleskin.cn/api/yggdrasil/authserver/oauth", url);
            assertEquals("authorized", token);
            assertEquals(
                ID,
                new JsonParser().parse(body)
                    .getAsJsonObject()
                    .get("uuid")
                    .getAsString());
            return minecraft;
        };
        DeviceAuthorization.Prompt prompt = fixture.begin(http, true);
        assertEquals("user_code=123456", prompt.page.getQuery());
        DeviceAuthorization.LoginResult result = fixture.await(http, prompt, () -> false);
        assertEquals("game", result.getAccessToken());
        assertEquals("client", result.getClientToken());
        assertEquals("Chosen", result.getProfileName());
        assertEquals(
            "renewal",
            fixture.renew(http, result.getRefreshToken(), UUID_ID, "Chosen")
                .getRefreshToken());
        minecraft.add(
            "selectedProfile",
            response(
                "id",
                UUID.randomUUID()
                    .toString(),
                "name",
                "Other"));
        assertThrows(IOException.class, () -> fixture.renew(http, "renewal", UUID_ID, "Chosen"));
    }

    @Test
    public void missingCharacterNameIsResolvedOnlyFromTheMatchingUuid() throws Exception {
        Fixture fixture = new Fixture(Provider.LITTLE_SKIN);
        JsonObject selected = new JsonObject();
        selected.add("selectedProfile", response("id", ID));
        String payload = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(
                selected.toString()
                    .getBytes(StandardCharsets.UTF_8));
        JsonObject minecraft = response("accessToken", "game");
        JsonArray available = new JsonArray();
        minecraft.add("availableProfiles", available);
        available.add(
            response(
                "id",
                UUID.randomUUID()
                    .toString(),
                "name",
                "Other"));
        Http http = (url, mime, body, token) -> {
            if (url.endsWith("/device_code")) return grant("https://open.littleskin.cn/oauth/link");
            if (url.endsWith("/token"))
                return response("access_token", "test", "id_token", "x." + payload + ".fixture");
            return minecraft;
        };
        assertThrows(IOException.class, () -> fixture.await(http, fixture.begin(http, false), () -> false));
        available.add(response("id", ID, "name", "Chosen"));
        assertEquals(
            "Chosen",
            fixture.await(http, fixture.begin(http, false), () -> false)
                .getProfileName());
    }

    @Test
    public void cancelledOrExpiredAttemptsCannotPollOrFinish() throws Exception {
        Fixture fixture = new Fixture(Provider.ELY_BY);
        JsonObject response = grant("https://account.ely.by/verify");
        Http http = (url, mime, body, token) -> {
            assertTrue(url.endsWith("/devicecode"));
            return response;
        };
        DeviceAuthorization.Prompt prompt = fixture.begin(http, false);
        assertThrows(IOException.class, () -> fixture.await(http, prompt, () -> true));
        response.addProperty("expires_in", 0);
        assertThrows(
            DeviceAuthorization.CodeExpiredException.class,
            () -> fixture.await(http, fixture.begin(http, false), () -> false));
        assertTrue(fixture.delays.isEmpty());
    }

    @Test
    public void transportReadsProviderErrorsAndNeverFollowsRedirects() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger refusals = new AtomicInteger();
        server.createContext("/refused", exchange -> {
            refusals.incrementAndGet();
            byte[] body = "{\"error\":\"access_denied\",\"description\":\"fixture\"}".getBytes(StandardCharsets.UTF_8);
            try {
                exchange.sendResponseHeaders(400, body.length);
                exchange.getResponseBody()
                    .write(body);
            } finally {
                exchange.close();
            }
        });
        server.createContext("/redirect", exchange -> {
            exchange.getResponseHeaders()
                .set("Location", "/refused");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.start();
        try {
            String root = "http://127.0.0.1:" + server.getAddress()
                .getPort();
            Http http = (url, mime, body, bearer) -> DeviceAuthorization
                .exchange((HttpURLConnection) new URL(root + url).openConnection(), mime, body, bearer);
            HttpStatusException redirect = assertThrows(
                HttpStatusException.class,
                () -> http.request("/redirect", null, null, "example"));
            assertEquals(302, redirect.getStatusCode());
            assertEquals(0, refusals.get());
            HttpStatusException refused = assertThrows(
                HttpStatusException.class,
                () -> http.request("/refused", "application/x-www-form-urlencoded", "test=1", null));
            assertEquals(400, refused.getStatusCode());
            assertTrue(refused.denied());
            assertFalse(
                refused.getMessage()
                    .contains("fixture"));
            assertEquals(1, refusals.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void refuseUnexpectedBrowserDestinationsAndHideProviderErrors() {
        Fixture fixture = new Fixture(Provider.ELY_BY);
        for (String page : Arrays.asList(
            "http://account.ely.by/",
            "https://account.ely.by.example.org/",
            "https://other@account.ely.by/",
            "https://account.ely.by:8888/",
            "https://open.littleskin.cn/")) {
            assertThrows(IOException.class, () -> fixture.begin((url, mime, body, bearer) -> grant(page), false));
        }
        HttpStatusException failure = new HttpStatusException(
            400,
            "{\"error\":\"access_denied\",\"message\":\"private\"}");
        assertTrue(failure.denied());
        assertFalse(
            failure.getMessage()
                .contains("private"));
    }
}
