package industries.angelic.wawelauth.wawelserver;

import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;

import industries.angelic.wawelauth.wawelcore.config.ServerConfig;
import industries.angelic.wawelauth.wawelcore.data.WawelUser;
import industries.angelic.wawelauth.wawelcore.storage.TokenDAO;
import industries.angelic.wawelauth.wawelcore.storage.UserDAO;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase;
import industries.angelic.wawelauth.wawelnet.NetException;
import industries.angelic.wawelauth.wawelnet.RequestContext;

/** Per-issuer, bounded, in-memory attempts. A restart discards unfinished sign-ins and setups. */
final class FactorService {

    interface Issuer {

        Object issue(WawelUser user, String clientToken, boolean requestUser);
    }

    private static final class Attempt {

        final UUID subject;
        final String passwordHash, client, generation;
        final long expires;
        final boolean requestUser;
        final byte[] setup;
        int remaining = 5;

        Attempt(WawelUser user, String client, String generation, long expires, boolean requestUser, byte[] setup) {
            subject = user.getUuid();
            passwordHash = user.getPasswordHash();
            this.client = client;
            this.generation = generation;
            this.expires = expires;
            this.requestUser = requestUser;
            this.setup = setup;
        }
    }

    private final Cache<String, Attempt> attempts = CacheBuilder.newBuilder()
        .maximumSize(2048)
        .expireAfterWrite(5, TimeUnit.MINUTES)
        .build();
    private final SqliteDatabase db;
    private final FactorStore store;
    private final TokenDAO tokens;
    private final UserDAO users;
    private final Clock clock;
    private final String issuer;
    private final RequestRateLimiter limits = new RequestRateLimiter();

    FactorService(SqliteDatabase db, Path state, ServerConfig config, UserDAO users, TokenDAO tokens, Clock clock) {
        this.db = db;
        this.store = new FactorStore(db, state);
        this.tokens = tokens;
        this.users = users;
        this.clock = clock;
        issuer = issuer(config);
    }

    static String issuer(ServerConfig config) {
        String root = config.getEffectiveApiRoot();
        if (!config.isLocalAuthEnabled() || !config.getHttp()
            .isHttpsEnabled() || root == null) return null;
        try {
            URI uri = URI.create(root);
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                && uri.getUserInfo() == null
                && uri.getQuery() == null
                && uri.getFragment() == null) return root;
        } catch (IllegalArgumentException ignored) {}
        return null;
    }

    Object transaction(Supplier<Object> action) {
        Object[] result = new Object[1];
        db.runInTransaction(() -> result[0] = action.get());
        return result[0];
    }

    void secure(RequestContext ctx) {
        if (!ctx.isSecureTransport() || issuer == null)
            throw NetException.forbidden("Two-step verification requires HTTPS and a configured HTTPS API root.");
    }

    private void limit(RequestContext ctx, UUID user) {
        String message = "Too many verification attempts. Try again later.";
        limits.check(true, "ip:" + ctx.getClientIp(), 60, 300, message);
        limits.check(true, "user:" + user, 10, 300, message);
    }

    private WawelUser current(UUID subject, String passwordHash) {
        WawelUser user = users.findByUuid(subject);
        if (user == null || user.isLocked() || !passwordHash.equals(user.getPasswordHash())) throw expired();
        return user;
    }

    private static NetException expired() {
        return NetException.forbidden("Verification expired. Start again.");
    }

    private Map<String, Object> begin(Attempt attempt) {
        String ticket = UUID.randomUUID()
            .toString();
        attempts.put(ticket, attempt);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("wawelFactor", 1);
        result.put("challenge", ticket);
        result.put("issuer", issuer);
        return result;
    }

    Object login(RequestContext ctx, WawelUser verified, String client, boolean requestUser, Issuer issue) {
        return transaction(() -> {
            WawelUser user = current(verified.getUuid(), verified.getPasswordHash());
            String generation = store.generation(user.getUuid());
            if (generation == null) return issue.issue(user, client, requestUser);
            secure(ctx);
            if (!"1".equals(ctx.optJsonString("wawelFactor")) || client.isEmpty() || client.length() > 128)
                throw NetException.forbidden("Two-step verification required. Use a compatible Wawel Auth client.");
            limits.check(true, "begin:" + user.getUuid(), 15, 300, "Too many sign-in attempts.");
            return begin(new Attempt(user, client, generation, clock.millis() + 90000, requestUser, null));
        });
    }

    private Attempt lookup(RequestContext ctx, boolean setup) {
        String ticket = ctx.requireJsonString("challenge");
        Attempt attempt = attempts.getIfPresent(ticket);
        if (attempt == null || setup != (attempt.setup != null)
            || !attempt.client.equals(ctx.requireJsonString(setup ? "accessToken" : "clientToken"))) throw expired();
        if (attempt.expires <= clock.millis() || --attempt.remaining < 0) {
            attempts.invalidate(ticket);
            throw expired();
        }
        return attempt;
    }

    Object complete(RequestContext ctx, Issuer issue) {
        secure(ctx);
        return transaction(() -> {
            Attempt attempt = lookup(ctx, false);
            // One submission per password proof. An error never authorizes a retry by a background task.
            attempts.invalidate(ctx.requireJsonString("challenge"));
            WawelUser user = current(attempt.subject, attempt.passwordHash);
            if (!attempt.generation.equals(store.generation(attempt.subject))) throw expired();
            verify(ctx, attempt.subject, attempt.generation);
            return issue.issue(user, attempt.client, attempt.requestUser);
        });
    }

    Object cancel(RequestContext ctx) {
        secure(ctx);
        return transaction(() -> {
            String ticket = ctx.requireJsonString("challenge");
            Attempt attempt = attempts.getIfPresent(ticket);
            if (attempt != null
                && attempt.client.equals(ctx.optJsonString(attempt.setup == null ? "clientToken" : "accessToken")))
                attempts.invalidate(ticket);
            return null;
        });
    }

    Object status(WawelUser user) {
        return Collections.singletonMap("enabled", store.generation(user.getUuid()) != null);
    }

    Object enroll(RequestContext ctx, WawelUser user) {
        secure(ctx);
        if (store.generation(user.getUuid()) != null) throw NetException.forbidden("Already enrolled.");
        limits.check(true, "setup:" + user.getUuid(), 5, 300, "Too many setup attempts.");
        byte[] secret = FactorStore.random(20);
        Map<String, Object> result = begin(
            new Attempt(user, ctx.requireJsonString("accessToken"), null, clock.millis() + 300000, false, secret));
        result.put("secret", FactorStore.setupKey(secret));
        result.put("username", user.getUsername());
        return result;
    }

    Object confirm(RequestContext ctx, WawelUser user) {
        secure(ctx);
        Attempt attempt = lookup(ctx, true);
        if (!user.getUuid()
            .equals(attempt.subject)
            || !user.getPasswordHash()
                .equals(attempt.passwordHash)
            || store.generation(attempt.subject) != null) throw expired();
        limit(ctx, attempt.subject);
        Object result = Collections.singletonMap(
            "recoveryCodes",
            store.enable(attempt.subject, attempt.setup, ctx.requireJsonString("code"), clock.millis()));
        Arrays.fill(attempt.setup, (byte) 0);
        revoke(attempt.subject);
        return result;
    }

    void disable(RequestContext ctx, UUID subject) {
        String generation = store.generation(subject);
        if (generation == null) throw expired();
        verify(ctx, subject, generation);
        store.disable(subject);
        revoke(subject);
    }

    void requireProof(RequestContext ctx, UUID subject) {
        String generation = store.generation(subject);
        if (generation != null) verify(ctx, subject, generation);
    }

    void checkTransport(RequestContext ctx, UUID subject) {
        if (store.generation(subject) != null) secure(ctx);
    }

    private void verify(RequestContext ctx, UUID subject, String generation) {
        secure(ctx);
        limit(ctx, subject);
        String code = ctx.optJsonString("code");
        if (code == null) throw NetException.forbidden("Enter an authenticator or recovery code.");
        if (store.consume(subject, generation, code, clock.millis())) revoke(subject);
    }

    void revoke(UUID subject) {
        tokens.deleteByUser(subject);
        attempts.asMap()
            .entrySet()
            .removeIf(entry -> entry.getValue().subject.equals(subject));
    }
}
