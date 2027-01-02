package industries.angelic.wawelauth.wawelserver;

import java.io.File;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import industries.angelic.wawelauth.wawelcore.WawelCore;
import industries.angelic.wawelauth.wawelcore.config.ServerConfig;
import industries.angelic.wawelauth.wawelcore.crypto.KeyManager;
import industries.angelic.wawelauth.wawelcore.crypto.PropertySigner;
import industries.angelic.wawelauth.wawelcore.data.ProfileProperty;
import industries.angelic.wawelauth.wawelcore.storage.InviteDAO;
import industries.angelic.wawelauth.wawelcore.storage.ProfileDAO;
import industries.angelic.wawelauth.wawelcore.storage.SessionDAO;
import industries.angelic.wawelauth.wawelcore.storage.TokenDAO;
import industries.angelic.wawelauth.wawelcore.storage.UserDAO;
import industries.angelic.wawelauth.wawelcore.storage.memory.InMemorySessionDAO;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteInviteDAO;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteProfileDAO;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteTokenDAO;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteUserDAO;
import industries.angelic.wawelauth.wawelnet.HttpRouter;

/**
 * Local Yggdrasil routes for one server. The host owns the database, HTTP workers and game events.
 */
public final class LocalAuthService {

    private static final int HTTP_WORKER_THREADS = 8;
    private static final int HTTP_WORKER_QUEUE_CAPACITY = 128;

    public static ExecutorService newHttpWorkerPool() {
        // Bounded pool keeps blocking route handlers (PBKDF2, fallback proxy, ImageIO)
        // off the Netty event loops shared with player connections.
        AtomicInteger threadIndex = new AtomicInteger(1);
        return new ThreadPoolExecutor(
            HTTP_WORKER_THREADS,
            HTTP_WORKER_THREADS,
            0L,
            TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<>(HTTP_WORKER_QUEUE_CAPACITY),
            runnable -> {
                Thread thread = new Thread(runnable, "WawelAuth-HTTP-Worker-" + threadIndex.getAndIncrement());
                thread.setDaemon(true);
                return thread;
            });

    }

    private final LocalAdmin admin;

    public void registerAdmin(ServerConfig config, AdminHost host) {
        admin.attach(host);
        new AdminWebService(
            host,
            config,
            userDAO,
            profileDAO,
            tokenDAO,
            inviteDAO,
            rateLimiter,
            textureFileStore,
            admin).registerRoutes(router);
    }

    public AdminHost.Profile localProfile(String name) {
        var profile = profileDAO.findByName(name);
        return profile == null ? null : new AdminHost.Profile(profile.getUuid(), profile.getName(), "local");
    }

    public LocalAdmin admin() {
        return admin;
    }

    private final KeyManager keyManager;
    private final HttpRouter router;
    final UserDAO userDAO;
    final ProfileDAO profileDAO;
    final TokenDAO tokenDAO;
    final InviteDAO inviteDAO;
    private final ProfileService profileService;
    private final SessionService sessionService;
    final FactorStore factorStore;
    final FactorService factors;
    final TextureFileStore textureFileStore;
    final RequestRateLimiter rateLimiter;

    public LocalAuthService(File stateDir, SqliteDatabase database, ServerConfig config, String version,
        Consumer<UUID> invalidate, Consumer<String> debug) {
        // Crypto
        keyManager = new KeyManager(stateDir);
        keyManager.loadOrGenerate();
        PropertySigner signer = new PropertySigner(keyManager);

        // DAOs
        userDAO = new SqliteUserDAO(database);
        tokenDAO = new SqliteTokenDAO(database);
        profileDAO = new SqliteProfileDAO(database);
        inviteDAO = new SqliteInviteDAO(database);
        SessionDAO sessionDAO = new InMemorySessionDAO(
            config.getTokens()
                .getSessionTimeoutMs(),
            10_000);

        // File stores
        textureFileStore = new TextureFileStore(stateDir);
        sweepOrphanedTextures();

        // Services
        profileService = new ProfileService(signer, config);
        rateLimiter = new RequestRateLimiter();
        factorStore = new FactorStore(database, stateDir.toPath());
        factors = new FactorService(database, factorStore, config, userDAO, tokenDAO, java.time.Clock.systemUTC());
        AuthService authService = new AuthService(
            userDAO,
            tokenDAO,
            profileDAO,
            inviteDAO,
            profileService,
            rateLimiter,
            factors,
            config);
        FallbackProxyService fallbackProxyService = new FallbackProxyService(config, debug);
        sessionService = new SessionService(
            tokenDAO,
            profileDAO,
            sessionDAO,
            profileService,
            fallbackProxyService,
            config,
            debug);
        TextureService textureService = new TextureService(
            tokenDAO,
            profileDAO,
            textureFileStore,
            config,
            invalidate,
            debug);
        admin = new LocalAdmin(this, database, config);
        // Router
        router = new HttpRouter();
        YggdrasilRoutes.register(
            router,
            config,
            keyManager,
            authService,
            sessionService,
            fallbackProxyService,
            textureService,
            profileService,
            profileDAO,
            textureFileStore,
            version);
    }

    public HttpRouter getRouter() {
        return router;
    }

    public KeyManager getKeyManager() {
        return keyManager;
    }

    public Map<String, Object> consumeLocalHasJoinedProfile(String username, String serverId, String ip) {
        return sessionService.consumeLocalHasJoinedProfile(username, serverId, ip);
    }

    /** Read after a committed upload or deletion, on the host's HTTP worker. */
    public ProfileProperty signedTextures(UUID id) {
        var profile = profileDAO.findByUuid(id);
        return profile == null ? null : profileService.buildTexturesProperty(profile, true);
    }

    public String localName(UUID id) {
        var profile = profileDAO.findByUuid(id);
        return profile == null ? null : profile.getName();
    }

    /** Available for the connected-player avatar on the public page. */
    public byte[] localSkin(UUID id) {
        var profile = profileDAO.findByUuid(id);
        return profile == null || profile.getSkinHash() == null ? null : textureFileStore.read(profile.getSkinHash());
    }

    private void sweepOrphanedTextures() {
        int deleted = 0;
        for (String hash : textureFileStore.listStoredHashes()) {
            if (!profileDAO.isTextureHashReferenced(hash)) {
                textureFileStore.delete(hash);
                deleted++;
            }
        }
        if (deleted > 0) {
            WawelCore.LOG.info("Deleted {} orphaned texture file(s).", deleted);
        }
    }

}
