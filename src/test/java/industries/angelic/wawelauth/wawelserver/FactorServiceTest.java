package industries.angelic.wawelauth.wawelserver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import javax.crypto.spec.SecretKeySpec;

import org.bouncycastle.util.encoders.Base32;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.eatthepath.otp.TimeBasedOneTimePasswordGenerator;
import com.google.gson.Gson;
import com.google.gson.JsonObject;

import industries.angelic.wawelauth.wawelcore.config.ServerConfig;
import industries.angelic.wawelauth.wawelcore.crypto.PasswordHasher;
import industries.angelic.wawelauth.wawelcore.data.WawelUser;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteProfileDAO;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteTokenDAO;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteUserDAO;
import industries.angelic.wawelauth.wawelnet.NetException;
import industries.angelic.wawelauth.wawelnet.RequestContext;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpVersion;

public class FactorServiceTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private final ServerConfig config = new ServerConfig();
    private final UUID user = UUID.randomUUID();
    private Instant now = Instant.ofEpochSecond(1700000000);
    private final Clock clock = new Clock() {

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(now, zone);
        }

        @Override
        public Instant instant() {
            return now;
        }
    };
    private SqliteDatabase db;
    private SqliteUserDAO users;
    private SqliteTokenDAO tokens;
    private AuthService auth;
    private FactorService factors;
    private Path state;
    private String secret, access, recovery;

    @Before
    public void setup() throws Exception {
        state = folder.getRoot()
            .toPath();
        config.setPublicBaseUrl("https://auth.example");
        config.setLocalAuthEnabled(true);
        restart();
        WawelUser account = new WawelUser();
        account.setUuid(user);
        account.setUsername("Fixture");
        PasswordHasher.HashResult hash = PasswordHasher.hash("example");
        account.setPasswordHash(hash.getHash());
        account.setPasswordSalt(hash.getSalt());
        users.create(account);
    }

    private void restart() {
        if (db != null) db.close();
        db = new SqliteDatabase(
            state.resolve("auth.db")
                .toFile());
        db.initialize();
        users = new SqliteUserDAO(db);
        tokens = new SqliteTokenDAO(db);
        factors = new FactorService(db, new FactorStore(db, state), config, users, tokens, clock);
        auth = new AuthService(
            users,
            tokens,
            new SqliteProfileDAO(db),
            null,
            new ProfileService(null, config),
            new RequestRateLimiter(),
            factors,
            config);
    }

    @After
    public void cleanup() {
        db.close();
    }

    private JsonObject call(Function<RequestContext, Object> operation, boolean tls, String action, String... pairs) {
        JsonObject body = new JsonObject();
        for (int i = 0; i < pairs.length; i += 2) body.addProperty(pairs[i], pairs[i + 1]);
        DefaultFullHttpRequest req = new DefaultFullHttpRequest(
            HttpVersion.HTTP_1_1,
            HttpMethod.POST,
            "/",
            Unpooled.copiedBuffer(body.toString(), StandardCharsets.UTF_8));
        try {
            Object result = operation.apply(
                new RequestContext(
                    req,
                    Collections.singletonMap("action", action),
                    new InetSocketAddress("127.0.0.1", 12345),
                    tls));
            return result == null ? null
                : new Gson().toJsonTree(result)
                    .getAsJsonObject();
        } finally {
            req.release();
        }
    }

    private JsonObject login() {
        return call(
            auth::authenticate,
            true,
            "",
            "username",
            "Fixture",
            "password",
            "example",
            "clientToken",
            "fixture",
            "wawelFactor",
            "1",
            "requestUser",
            "true");
    }

    private String code() throws Exception {
        return new TimeBasedOneTimePasswordGenerator()
            .generateOneTimePasswordString(new SecretKeySpec(Base32.decode(secret), "HmacSHA1"), now, Locale.ROOT);
    }

    private String setupTicket() {
        access = login().get("accessToken")
            .getAsString();
        JsonObject setup = call(
            auth::manageFactor,
            true,
            "enroll",
            "accessToken",
            access,
            "currentPassword",
            "example");
        secret = setup.get("secret")
            .getAsString();
        return setup.get("challenge")
            .getAsString();
    }

    private void enable() throws Exception {
        String ticket = setupTicket();
        assertNotNull(tokens.findByAccessToken(access));
        assertFalse(
            call(auth::manageFactor, true, "status", "accessToken", access).get("enabled")
                .getAsBoolean());
        JsonObject response = call(
            auth::manageFactor,
            true,
            "confirm",
            "accessToken",
            access,
            "challenge",
            ticket,
            "code",
            code());
        assertEquals(
            8,
            response.getAsJsonArray("recoveryCodes")
                .size());
        recovery = response.getAsJsonArray("recoveryCodes")
            .get(0)
            .getAsString();
        assertNull(tokens.findByAccessToken(access));
    }

    private String pending() {
        JsonObject pending = login();
        assertFalse(pending.has("accessToken"));
        assertFalse(pending.has("availableProfiles"));
        assertEquals(
            config.getEffectiveApiRoot(),
            pending.get("issuer")
                .getAsString());
        return pending.get("challenge")
            .getAsString();
    }

    private String complete(String ticket, String proof) {
        JsonObject result = call(
            auth::manageFactor,
            true,
            "complete",
            "challenge",
            ticket,
            "clientToken",
            "fixture",
            "code",
            proof);
        assertTrue(result.has("user"));
        return result.get("accessToken")
            .getAsString();
    }

    @Test
    public void confirmConsumesFirstStepAndRestartPreservesEnrollment() throws Exception {
        enable();
        String old = pending();
        restart();
        assertThrows(NetException.class, () -> complete(old, code()));
        assertThrows(NetException.class, () -> complete(pending(), code()));
        assertThrows(
            NetException.class,
            () -> call(auth::authenticate, true, "", "username", "Fixture", "password", "example"));
        assertThrows(
            NetException.class,
            () -> call(
                auth::authenticate,
                false,
                "",
                "username",
                "Fixture",
                "password",
                "example",
                "wawelFactor",
                "1"));
        now = now.plusSeconds(30);
        String ticket = pending();
        String token = complete(ticket, code());
        assertNotNull(tokens.findByAccessToken(token));
        assertThrows(NetException.class, () -> complete(ticket, recovery));
        assertEquals(
            1,
            tokens.findByUser(user)
                .size());
    }

    @Test
    public void pendingSetupIsOptionalBoundAndExpires() throws Exception {
        String setup = setupTicket();
        assertThrows(NetException.class, () -> call(auth::manageFactor, false, "status", "accessToken", access));
        assertThrows(
            NetException.class,
            () -> call(auth::manageFactor, true, "confirm", "accessToken", access, "challenge", setup, "code", "bad"));
        now = now.plusSeconds(300);
        assertThrows(
            NetException.class,
            () -> call(auth::manageFactor, true, "confirm", "accessToken", access, "challenge", setup, "code", code()));
        assertTrue(login().has("accessToken"));
        assertFalse(Files.exists(state.resolve("wawel-factor.key")));
    }

    @Test
    public void loginExpiryCancellationAndClientBinding() throws Exception {
        enable();
        String ticket = pending();
        assertThrows(
            NetException.class,
            () -> call(
                auth::manageFactor,
                true,
                "complete",
                "challenge",
                ticket,
                "clientToken",
                "different",
                "code",
                recovery));
        call(auth::manageFactor, true, "cancel", "challenge", ticket, "clientToken", "fixture");
        assertThrows(NetException.class, () -> complete(ticket, recovery));
        String expired = pending();
        now = now.plusSeconds(90);
        assertThrows(NetException.class, () -> complete(expired, recovery));
        assertTrue(
            tokens.findByUser(user)
                .isEmpty());
    }

    @Test
    public void oneTimeStepCanOnlyIssueOneSession() throws Exception {
        enable();
        now = now.plusSeconds(30);
        String first = pending(), second = pending(), proof = code();
        CompletableFuture<Integer> left = CompletableFuture.supplyAsync(() -> submit(first, proof));
        CompletableFuture<Integer> right = CompletableFuture.supplyAsync(() -> submit(second, proof));
        assertEquals(1, left.join() + right.join());
    }

    private int submit(String ticket, String proof) {
        try {
            complete(ticket, proof);
            return 1;
        } catch (NetException e) {
            return 0;
        }
    }

    @Test
    public void recoveryIsAtomicWithIssuanceAndKeepsFactorEnabled() throws Exception {
        enable();
        now = now.plusSeconds(30);
        String previous = complete(pending(), code());
        String failed = pending();
        assertThrows(
            IllegalStateException.class,
            () -> call(
                ctx -> factors.complete(ctx, (u, c, r) -> { throw new IllegalStateException("fixture"); }),
                true,
                "complete",
                "clientToken",
                "fixture",
                "challenge",
                failed,
                "code",
                recovery));
        assertNotNull(tokens.findByAccessToken(previous));
        String token = complete(pending(), recovery);
        assertNull(tokens.findByAccessToken(previous));
        assertThrows(NetException.class, () -> complete(pending(), recovery));
        assertTrue(
            call(auth::manageFactor, true, "status", "accessToken", token).get("enabled")
                .getAsBoolean());
        now = now.plusSeconds(30);
        call(auth::manageFactor, true, "disable", "accessToken", token, "currentPassword", "example", "code", code());
        assertNull(tokens.findByAccessToken(token));
        assertTrue(login().has("accessToken"));
    }

    @Test
    public void credentialOperationsRequireFreshProof() throws Exception {
        enable();
        String token = complete(pending(), recovery);
        assertThrows(
            NetException.class,
            () -> call(
                auth::changePassword,
                true,
                "",
                "accessToken",
                token,
                "currentPassword",
                "example",
                "newPassword",
                "changed"));
        assertThrows(
            NetException.class,
            () -> call(auth::deleteAccount, true, "", "accessToken", token, "currentPassword", "example"));
        now = now.plusSeconds(30);
        call(
            auth::changePassword,
            true,
            "",
            "accessToken",
            token,
            "currentPassword",
            "example",
            "newPassword",
            "changed",
            "code",
            code());
        now = now.plusSeconds(30);
        call(auth::deleteAccount, true, "", "accessToken", token, "currentPassword", "changed", "code", code());
        assertNull(users.findByUuid(user));
        assertNull(new FactorStore(db, state).generation(user));
    }

    @Test
    public void rotationPreservesUsedStepsAndRecoveryStateAcrossRestarts() throws Exception {
        enable();
        FactorStore store = new FactorStore(db, state);
        Path original = store.activeKey();
        byte[] before = Files.readAllBytes(original);
        String generation = store.generation(user);
        assertNotNull(complete(pending(), recovery));
        store.rotateKey();
        Path rotated = store.activeKey();
        assertFalse(original.equals(rotated));
        assertFalse(java.util.Arrays.equals(before, Files.readAllBytes(rotated)));
        assertTrue(java.util.Arrays.equals(before, Files.readAllBytes(original)));
        assertEquals(generation, store.generation(user));
        restart();
        store = new FactorStore(db, state);
        assertEquals(rotated, store.activeKey());
        assertThrows(NetException.class, () -> complete(pending(), code()));
        assertThrows(NetException.class, () -> complete(pending(), recovery));
        now = now.plusSeconds(30);
        assertNotNull(complete(pending(), code()));
        store.rotateKey();
        assertFalse(rotated.equals(store.activeKey()));
        now = now.plusSeconds(30);
        assertNotNull(complete(pending(), code()));
    }

    @Test
    public void failedRotationRollsBackReEncryption() throws Exception {
        FactorStore store = new FactorStore(db, state);
        assertThrows(IllegalStateException.class, store::rotateKey);
        assertFalse(Files.exists(store.activeKey()));
        enable();
        Path original = store.activeKey();
        db.execute(conn -> {
            try (java.sql.Statement stmt = conn.createStatement()) {
                stmt.execute(
                    "CREATE TEMP TRIGGER fail_key BEFORE INSERT ON factor_key BEGIN SELECT RAISE(ABORT,'fixture'); END");
            }
        });
        assertThrows(RuntimeException.class, store::rotateKey);
        assertEquals(original, store.activeKey());
        restart();
        now = now.plusSeconds(30);
        assertNotNull(complete(pending(), code()));
    }

    @Test
    public void rotatedKeyCannotFallBackToAPreviousFile() throws Exception {
        enable();
        FactorStore store = new FactorStore(db, state);
        Path original = store.activeKey();
        store.rotateKey();
        Path active = store.activeKey();
        Files.move(active, state.resolve("backup.key"));
        assertThrows(java.io.UncheckedIOException.class, store::rotateKey);
        assertFalse(Files.exists(active));
        Files.copy(original, active);
        assertThrows(java.io.UncheckedIOException.class, store::rotateKey);
        now = now.plusSeconds(30);
        assertThrows(NetException.class, () -> complete(pending(), code()));
        assertNotNull(complete(pending(), recovery));
    }

    @Test
    public void missingKeyLeavesRecoveryAvailable() throws Exception {
        enable();
        Path key = state.resolve("wawel-factor.key");
        Files.move(key, state.resolve("backup.key"));
        now = now.plusSeconds(30);
        assertThrows(NetException.class, () -> complete(pending(), code()));
        assertFalse(Files.exists(key));
        assertNotNull(complete(pending(), recovery));
    }

    @Test
    public void pendingProofDoesNotSurviveAChangedPassword() throws Exception {
        enable();
        String ticket = pending();
        WawelUser updated = users.findByUuid(user);
        PasswordHasher.HashResult hash = PasswordHasher.hash("changed");
        updated.setPasswordHash(hash.getHash());
        updated.setPasswordSalt(hash.getSalt());
        users.update(updated);
        assertThrows(NetException.class, () -> complete(ticket, recovery));
        assertTrue(
            tokens.findByUser(user)
                .isEmpty());
    }

    @Test
    public void capabilityRequiresAnEnabledHttpsListenerAndAnHttpsIssuer() {
        assertNotNull(FactorService.issuer(config));
        config.getHttp()
            .setHttpsEnabled(false);
        assertNull(FactorService.issuer(config));
        config.getHttp()
            .setHttpsEnabled(true);
        config.setPublicBaseUrl("http://auth.example");
        assertNull(FactorService.issuer(config));
    }
}
