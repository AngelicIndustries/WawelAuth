package industries.angelic.wawelauth.wawelcore.session;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.After;
import org.junit.Assert;
import org.junit.Test;

import com.sun.net.httpserver.HttpServer;

import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.data.UuidUtil;

public class SessionVerifierTest {

    private static final UUID ID = UUID.fromString("12345678-0000-4000-8000-000000000001");
    private final List<String> requests = Collections.synchronizedList(new ArrayList<>());
    private final List<String> messages = new ArrayList<>();
    private final SessionVerifier verifier = new SessionVerifier(messages::add);
    private HttpServer server;

    @After
    public void stop() {
        if (server != null) server.stop(0);
    }

    private FallbackServer provider(String path, int status, String response) throws IOException {
        if (server == null) {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.start();
        }
        server.createContext(path, exchange -> {
            requests.add(
                exchange.getRequestURI()
                    .toASCIIString());
            byte[] body = response.getBytes(StandardCharsets.UTF_8);
            try {
                exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
                if (body.length != 0) exchange.getResponseBody()
                    .write(body);
            } finally {
                exchange.close();
            }
        });
        FallbackServer fallback = new FallbackServer();
        fallback.setName("  Provider  ");
        fallback.setSessionServerUrl(
            "http://127.0.0.1:" + server.getAddress()
                .getPort() + path + "///");
        return fallback;
    }

    @Test
    public void explicitIpCheckEncodesTheClientAddress() throws Exception {
        FallbackServer server = provider("/ip", 204, "");
        verifier.verifyFallbacks("Jack", "hash", Collections.singletonList(server), "2001:db8::1");
        Assert.assertEquals(
            Collections
                .singletonList("/ip/session/minecraft/hasJoined?username=Jack&serverId=hash&ip=2001%3Adb8%3A%3A1"),
            requests);
    }

    @Test
    public void proxyDoesNotFollowAProviderRedirectToAnotherIssuer() throws Exception {
        provider("/other", 200, "{\"id\":\"" + ID + "\"}");
        server.createContext("/redirect", exchange -> {
            exchange.getResponseHeaders()
                .set("Location", "/other");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        FallbackServer redirect = new FallbackServer();
        redirect.setSessionServerUrl(
            "http://127.0.0.1:" + server.getAddress()
                .getPort() + "/redirect");
        Assert.assertNull(
            SessionVerifier.forProxy(messages::add)
                .verifyFallbacks("Jack", "hash", Collections.singletonList(redirect)));
        Assert.assertTrue(requests.isEmpty());
    }

    @Test
    public void localWinsBeforeFallbackAndUsesAnIndependentIssuer() throws Exception {
        FallbackServer fallback = provider("/unused", 204, "");
        SessionVerifier.Verified hit = verifier.verify("Jack", "hash", (name, serverId) -> {
            requests.add(name + " " + serverId);
            Map<String, Object> result = new HashMap<>();
            result.put("id", ID.toString());
            result.put("name", "  ");
            return result;
        }, "https://example.test/sessionserver", Collections.singletonList(fallback));
        Assert.assertEquals(Collections.singletonList("Jack hash"), requests);
        Assert.assertEquals("local", hit.issuer);
        Assert.assertEquals("local", hit.providerName);
        Assert.assertEquals("https://example.test/sessionserver", hit.sessionUrl);
        Assert.assertEquals(ID, hit.profile.id);
        Assert.assertEquals("Jack", hit.profile.name);
    }

    @Test
    public void firstConfirmingProviderWinsAndPreservesProfileProperties() throws Exception {
        FallbackServer disabled = provider("/disabled", 200, "{}");
        disabled.setEnabled(false);
        FallbackServer miss = provider("/miss", 204, "");
        FallbackServer bad = provider("/bad", 200, "{");
        FallbackServer hit = provider(
            "/Case",
            200,
            "{\"id\":\"" + UuidUtil.toUnsigned(ID)
                + "\",\"name\":\"ProviderName\",\"properties\":[null,{},"
                + "{\"name\":\"textures\",\"value\":\"original\",\"signature\":\"signed\"},"
                + "{\"name\":\"extra\",\"value\":\"unsigned\"}]}");
        SessionVerifier.Verified result = verifier.verify("A + B", "sample&hash", (name, hash) -> {
            requests.add("local");
            return null;
        }, null, Arrays.asList(null, disabled, miss, bad, hit, provider("/later", 200, "{}")));
        String suffix = "/session/minecraft/hasJoined?username=A+%2B+B&serverId=sample%26hash";
        Assert.assertEquals(Arrays.asList("local", "/miss" + suffix, "/bad" + suffix, "/Case" + suffix), requests);
        Assert.assertEquals(ID, result.profile.id);
        Assert.assertEquals("ProviderName", result.profile.name);
        Assert.assertEquals("Provider", result.providerName);
        Assert.assertEquals(
            "http://127.0.0.1:" + server.getAddress()
                .getPort() + "/Case",
            result.issuer);
        Assert.assertEquals(result.issuer, result.sessionUrl);
        Assert.assertEquals(2, result.profile.properties.size());
        Assert.assertEquals(
            "original",
            result.profile.properties.get(0)
                .getValue());
        Assert.assertEquals(
            "signed",
            result.profile.properties.get(0)
                .getSignature());
        Assert.assertFalse(
            result.profile.properties.get(1)
                .hasSignature());
        Assert.assertFalse(
            messages.toString()
                .contains("sample"));
    }

    @Test
    public void incompleteOrUnconfirmedJoinsDoNotProduceAnIdentity() throws Exception {
        List<FallbackServer> servers = Arrays
            .asList(provider("/empty", 403, ""), provider("/invalid", 200, "{\"id\":\"bad\"}"));
        Assert.assertNull(verifier.verify("", "hash", (n, h) -> { throw new AssertionError(); }, null, servers));
        Assert.assertNull(verifier.verifyFallbacks("Jack", "", servers));
        Assert.assertTrue(requests.isEmpty());
        Assert.assertNull(
            verifier.verify("Jack", "hash", (n, h) -> Collections.singletonMap("id", "bad"), null, servers));
        Assert.assertEquals(2, requests.size());
    }

    @Test
    public void publicProfileLookupUsesTheSignedPropertyEndpoint() throws Exception {
        FallbackServer api = provider("/root", 200, "{\"id\":\"" + ID + "\"}");
        SessionProfile result = verifier.profile(api.getSessionServerUrl(), ID, "Jack");
        Assert.assertEquals("Jack", result.name);
        Assert.assertEquals(ID, result.id);
        Assert.assertEquals(
            Collections.singletonList("/root/session/minecraft/profile/" + UuidUtil.toUnsigned(ID) + "?unsigned=false"),
            requests);
    }

    @Test
    public void sessionEndpointFormsKeepPathCase() {
        for (String suffix : Arrays.asList("", "/session/", "/session/minecraft///")) {
            Assert.assertEquals(
                "https://example.test/Case/session/minecraft",
                SessionVerifier.minecraftBase(" example.test/Case" + suffix + " "));
        }
        Assert.assertEquals(
            "https://example.test/sessionserver/session/minecraft",
            SessionVerifier.minecraftBase("https://example.test/sessionserver"));
        Assert.assertNull(SessionVerifier.minecraftBase("  "));
        Assert.assertNull(SessionVerifier.minecraftBase("file:///not-http"));
    }
}
