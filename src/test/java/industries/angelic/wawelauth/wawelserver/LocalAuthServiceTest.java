package industries.angelic.wawelauth.wawelserver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import industries.angelic.wawelauth.wawelcore.config.RegistrationPolicy;
import industries.angelic.wawelauth.wawelcore.config.ServerConfig;
import industries.angelic.wawelauth.wawelcore.crypto.PropertyVerifier;
import industries.angelic.wawelauth.wawelcore.data.UuidUtil;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase;
import industries.angelic.wawelauth.wawelnet.BinaryResponse;
import industries.angelic.wawelauth.wawelnet.HttpRouter;
import industries.angelic.wawelauth.wawelnet.RequestContext;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpVersion;

/** Real routes and storage with no game, listener, launcher or external providers. */
public class LocalAuthServiceTest {

    private static final Gson GSON = new Gson();
    private static final String ROOT = "/accounts";
    private static final String LOGIN = "/authserver/authenticate";
    private static final String JOIN = "/sessionserver/session/minecraft/join";

    @Rule
    public final TemporaryFolder state = new TemporaryFolder();

    private final List<UUID> invalidated = new ArrayList<>();
    private final JsonObject credentials = new JsonObject();
    private LocalAuthService local;
    private SqliteDatabase database;

    @Before
    public void start() {
        credentials.addProperty("username", "Example");
        credentials.addProperty("password", "synthetic");
        ServerConfig config = new ServerConfig();
        config.setPublicBaseUrl("https://example.invalid");
        config.setApiRoot("accounts");
        config.getRegistration()
            .setPolicy(RegistrationPolicy.OPEN);
        database = new SqliteDatabase(new File(state.getRoot(), "wawelauth.db"));
        database.initialize();
        local = new LocalAuthService(state.getRoot(), database, config, "test", invalidated::add, ignored -> {});
    }

    @After
    public void stop() {
        if (database != null) database.close();
    }

    @Test
    public void accountsAndSigningKeyPersistButPendingJoinsDoNot() throws Exception {
        JsonObject metadata = metadata();
        assertEquals(
            "test",
            metadata.getAsJsonObject("meta")
                .get("implementationVersion")
                .getAsString());
        JsonObject profile = post("/api/wawelauth/register", credentials);
        JsonObject login = post(LOGIN, credentials);
        assertEquals(profile, login.getAsJsonObject("selectedProfile"));
        join(login, "before");

        stop();
        start();
        assertEquals(metadata.get("signaturePublickey"), metadata().get("signaturePublickey"));
        assertNull(local.consumeLocalHasJoinedProfile("Example", "before", null));
        login = post(LOGIN, credentials);
        assertEquals(profile, login.getAsJsonObject("selectedProfile"));
        join(login, "after");
        JsonObject joined = consume("after");
        assertEquals(profile.get("id"), joined.get("id"));
        assertEquals(profile.get("name"), joined.get("name"));
        assertNull(local.consumeLocalHasJoinedProfile("Example", "after", null));
    }

    @Test
    public void uploadedSkinIsSignedAndServedAtThisHostsApiRoot() throws Exception {
        String id = post("/api/wawelauth/register", credentials).get("id")
            .getAsString();
        JsonObject login = post(LOGIN, credentials);
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(
            ("--skin\r\nContent-Disposition: form-data; name=\"file\"; filename=\"skin.png\"\r\n"
                + "Content-Type: image/png\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        ImageIO.write(new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB), "png", body);
        body.write("\r\n--skin--\r\n".getBytes(StandardCharsets.US_ASCII));
        String path = ROOT + "/api/user/profile/" + id + "/skin";
        assertNull(request(HttpMethod.PUT, path, body.toByteArray(), "multipart/form-data; boundary=skin", login));
        assertEquals(Collections.singletonList(UuidUtil.fromUnsigned(id)), invalidated);

        join(login, "skin");
        JsonObject texture = consume("skin").getAsJsonArray("properties")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            "textures",
            texture.get("name")
                .getAsString());
        String value = texture.get("value")
            .getAsString();
        assertTrue(
            PropertyVerifier.verify(
                value,
                texture.get("signature")
                    .getAsString(),
                local.getKeyManager()
                    .getPublicKey()));
        JsonObject decoded = GSON.fromJson(
            new String(
                Base64.getDecoder()
                    .decode(value),
                StandardCharsets.UTF_8),
            JsonObject.class);
        String url = decoded.getAsJsonObject("textures")
            .getAsJsonObject("SKIN")
            .get("url")
            .getAsString();
        assertTrue(url.startsWith("https://example.invalid/accounts/textures/"));
        BinaryResponse response = (BinaryResponse) request(
            HttpMethod.GET,
            URI.create(url)
                .getPath(),
            new byte[0],
            null,
            null);
        assertEquals("image/png", response.getContentType());
        assertTrue(response.getData().length > 0);
        assertNull(request(HttpMethod.DELETE, path, new byte[0], null, login));
        assertEquals(2, invalidated.size());
        assertEquals(invalidated.get(0), invalidated.get(1));
    }

    private JsonObject metadata() throws Exception {
        return GSON.toJsonTree(request(HttpMethod.GET, ROOT, new byte[0], null, null))
            .getAsJsonObject();
    }

    private void join(JsonObject login, String serverId) throws Exception {
        JsonObject body = new JsonObject();
        body.add(
            "selectedProfile",
            login.getAsJsonObject("selectedProfile")
                .get("id"));
        body.add("accessToken", login.get("accessToken"));
        body.addProperty("serverId", serverId);
        assertNull(post(JOIN, body));
    }

    private JsonObject consume(String serverId) {
        return GSON.toJsonTree(local.consumeLocalHasJoinedProfile("Example", serverId, null))
            .getAsJsonObject();
    }

    private JsonObject post(String path, JsonObject body) throws Exception {
        Object result = request(
            HttpMethod.POST,
            ROOT + path,
            GSON.toJson(body)
                .getBytes(StandardCharsets.UTF_8),
            "application/json",
            null);
        return result == null ? null
            : GSON.toJsonTree(result)
                .getAsJsonObject();
    }

    private Object request(HttpMethod method, String path, byte[] data, String type, JsonObject login)
        throws Exception {
        HttpRouter.MatchResult match = local.getRouter()
            .match(method, path);
        assertNotNull(path, match);
        DefaultFullHttpRequest req = new DefaultFullHttpRequest(
            HttpVersion.HTTP_1_1,
            method,
            path,
            Unpooled.wrappedBuffer(data));
        try {
            if (type != null) req.headers()
                .set("Content-Type", type);
            if (login != null) req.headers()
                .set(
                    "Authorization",
                    "Bearer " + login.get("accessToken")
                        .getAsString());
            return match.getHandler()
                .handle(new RequestContext(req, match.getPathParams(), new InetSocketAddress("127.0.0.1", 1234), true));
        } finally {
            req.release();
        }
    }
}
