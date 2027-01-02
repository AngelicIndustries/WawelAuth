package industries.angelic.wawelauth.wawelserver;

import java.net.URI;
import java.time.Clock;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;

import industries.angelic.wawelauth.wawelcore.config.ServerConfig;
import industries.angelic.wawelauth.wawelcore.config.ServerConfig.Admin.FactorReset;
import industries.angelic.wawelauth.wawelcore.data.WawelUser;
import industries.angelic.wawelauth.wawelcore.storage.TokenDAO;
import industries.angelic.wawelauth.wawelcore.storage.UserDAO;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase;
import industries.angelic.wawelauth.wawelnet.NetException;
import industries.angelic.wawelauth.wawelnet.RequestContext;

/** Per-issuer, bounded, in-memory attempts. A restart discards unfinished sign-ins and setups. */
final class FactorService {

    interface Issuer {

        Map<String, Object> issue(WawelUser user, String clientToken, boolean requestUser);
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
    // Only a recent recovery proof on this exact session can replace a lost device without another code.
    private final Cache<UUID, Attempt> recoveries = CacheBuilder.newBuilder()
        .maximumSize(2048)
        .expireAfterWrite(5, TimeUnit.MINUTES)
        .build();
    private final SqliteDatabase db;
    private final FactorStore store;
    private final TokenDAO tokens;
    private final UserDAO users;
    private final Clock clock;
    private final ServerConfig config;
    private final String issuer;
    private final RequestRateLimiter limits = new RequestRateLimiter();

    FactorService(SqliteDatabase db, FactorStore store, ServerConfig config, UserDAO users, TokenDAO tokens,
        Clock clock) {
        this.db = db;
        this.store = store;
        this.tokens = tokens;
        this.users = users;
        this.clock = clock;
        this.config = config;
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
            boolean recovered = consume(ctx, attempt.subject, attempt.generation);
            if (recovered) revoke(attempt.subject);
            Map<String, Object> response = issue.issue(user, attempt.client, attempt.requestUser);
            if (recovered) rememberRecovery(user, (String) response.get("accessToken"), attempt.generation);
            return response;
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

    private void rememberRecovery(WawelUser user, String token, String generation) {
        recoveries.put(user.getUuid(), new Attempt(user, token, generation, clock.millis() + 300000, false, null));
    }

    private boolean recentRecovery(RequestContext ctx, WawelUser user, String generation) {
        Attempt recovery = recoveries.getIfPresent(user.getUuid());
        return recovery != null && recovery.expires > clock.millis()
            && recovery.client.equals(ctx.requireJsonString("accessToken"))
            && recovery.generation.equals(generation)
            && recovery.passwordHash.equals(user.getPasswordHash());
    }

    Object status(RequestContext ctx, WawelUser user) {
        String generation = store.generation(user.getUuid());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("enabled", generation != null);
        if (generation != null) {
            result.put("remaining", store.remaining(user.getUuid()));
            result.put("recentRecovery", recentRecovery(ctx, user, generation));
        }
        return result;
    }

    Object regenerate(RequestContext ctx, UUID subject) {
        String generation = store.generation(subject);
        if (generation == null) throw expired();
        consume(ctx, subject, generation);
        revoke(subject);
        return Collections.singletonMap("recoveryCodes", store.regenerate(subject));
    }

    Object setup(RequestContext ctx, WawelUser user, boolean replace) {
        secure(ctx);
        UUID subject = user.getUuid();
        String generation = store.generation(subject);
        if (replace && generation == null) throw expired();
        if (!replace && generation != null) throw NetException.forbidden("Already enrolled.");
        limits.check(true, "setup:" + subject, 5, 300, "Too many setup attempts.");
        if (replace && !recentRecovery(ctx, user, generation)) {
            if (ctx.optJsonString("code") == null)
                throw NetException.forbidden("Reopen two-step settings and enter a fresh code.");
            if (consume(ctx, subject, generation))
                rememberRecovery(user, ctx.requireJsonString("accessToken"), generation);
        }
        byte[] secret = FactorStore.random(20);
        Map<String, Object> result = begin(
            new Attempt(
                user,
                ctx.requireJsonString("accessToken"),
                generation,
                clock.millis() + 300000,
                false,
                secret));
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
            || !Objects.equals(attempt.generation, store.generation(attempt.subject))) throw expired();
        limit(ctx, attempt.subject);
        // The transaction restores the old authenticator and codes if verification or installation fails.
        if (attempt.generation != null) store.disable(attempt.subject);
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
        consume(ctx, subject, generation);
        store.disable(subject);
        revoke(subject);
    }

    void requireProof(RequestContext ctx, UUID subject) {
        String generation = store.generation(subject);
        if (generation != null && consume(ctx, subject, generation)) revoke(subject);
    }

    void checkTransport(RequestContext ctx, UUID subject) {
        if (store.generation(subject) != null) secure(ctx);
    }

    private boolean consume(RequestContext ctx, UUID subject, String generation) {
        secure(ctx);
        limit(ctx, subject);
        String code = ctx.optJsonString("code");
        if (code == null) throw NetException.forbidden("Enter an authenticator or recovery code.");
        return store.consume(subject, generation, code, clock.millis());
    }

    /** One pending confirmation per authenticated admin session, plus one for the dedicated console. */
    static final class Reset {

        final boolean panel;
        private UUID subject;
        private String generation, confirmation;
        private long expires;

        Reset(boolean panel) {
            this.panel = panel;
        }
    }

    boolean canReset(boolean panel) {
        FactorReset policy = config.getAdmin()
            .getFactorReset();
        return policy == FactorReset.CONSOLE_AND_PANEL || (!panel && policy == FactorReset.CONSOLE_ONLY);
    }

    String reset(Reset pending, UUID subject, String confirmation) {
        return (String) transaction(() -> {
            if (!canReset(pending.panel)) throw NetException.forbidden("2FA reset is disabled here.");
            String generation = store.generation(subject);
            if (generation == null) throw NetException.forbidden("Two-step verification is already off.");
            if (confirmation == null) {
                pending.subject = subject;
                pending.generation = generation;
                pending.confirmation = UUID.randomUUID()
                    .toString()
                    .substring(0, 8);
                pending.expires = clock.millis() + 60000;
                return pending.confirmation;
            }
            if (!confirmation.equals(pending.confirmation) || clock.millis() >= pending.expires
                || !subject.equals(pending.subject)
                || !generation.equals(pending.generation))
                throw NetException.forbidden("Invalid or expired confirmation. Request a new 2FA reset.");
            pending.confirmation = null;
            store.disable(subject);
            revoke(subject);
            return null;
        });
    }

    void revoke(UUID subject) {
        tokens.deleteByUser(subject);
        recoveries.invalidate(subject);
        attempts.asMap()
            .entrySet()
            .removeIf(entry -> entry.getValue().subject.equals(subject));
    }
}
