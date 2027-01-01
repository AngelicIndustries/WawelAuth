package industries.angelic.wawelauth.wawelserver;

import java.io.File;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import industries.angelic.wawelauth.Config;
import industries.angelic.wawelauth.Tags;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.packet.PacketHandler;
import industries.angelic.wawelauth.packet.SkinInvalidatePacket;
import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.config.ServerConfig;
import industries.angelic.wawelauth.wawelcore.crypto.KeyManager;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames;
import industries.angelic.wawelauth.wawelcore.storage.InviteDAO;
import industries.angelic.wawelauth.wawelcore.storage.ProfileDAO;
import industries.angelic.wawelauth.wawelcore.storage.TokenDAO;
import industries.angelic.wawelauth.wawelcore.storage.UserDAO;
import industries.angelic.wawelauth.wawelcore.storage.UserListProviderBindingDAO;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteUserListProviderBindingDAO;
import industries.angelic.wawelauth.wawelcore.util.AddressDiagnostics;
import industries.angelic.wawelauth.wawelnet.HttpRouter;

/**
 * Singleton composition root for the Yggdrasil server module.
 * <p>
 * Initializes database, crypto, DAOs, services, and the HTTP router.
 */
public class WawelServer {

    private static final int HTTP_WORKER_THREADS = 8;
    private static final int HTTP_WORKER_QUEUE_CAPACITY = 128;

    private static WawelServer instance;

    private final File stateDir, world, root;
    private final ServerConfig serverConfig;
    private final SqliteDatabase database;
    private final ServerNames names;
    private final LocalAuthService local;
    private final UserListProviderBindingDAO userListProviderBindingDAO;
    private final PublicPageService publicPageService;
    private final ExecutorService httpWorkerPool;
    private final AtomicBoolean rotatingFactorKey = new AtomicBoolean();

    private WawelServer(File stateDir, File world, File root) {
        WawelAuth.LOG.info("Starting Wawel Auth server module...");

        // Bounded pool keeps blocking route handlers (PBKDF2, fallback proxy, ImageIO)
        // off the Netty event loops shared with player connections.
        AtomicInteger threadIndex = new AtomicInteger(1);
        httpWorkerPool = new ThreadPoolExecutor(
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

        if (!stateDir.exists() && !stateDir.mkdirs()) {
            throw new RuntimeException("Failed to create state directory: " + stateDir.getAbsolutePath());
        }

        ServerConfig config = Config.server();
        this.serverConfig = config;
        this.stateDir = stateDir;
        this.world = world;
        this.root = root;

        // Database
        database = new SqliteDatabase(new File(stateDir, "wawelauth.db"));
        database.initialize();
        names = config.isUniquePlayerNames()
            ? LegacyNameMigration.open(database, config, stateDir, world, root, LegacyStorageNames.rules())
            : null;

        warnAboutRefusedAddresses(config);

        // Discover fallback providers' public signing keys
        FallbackKeyDiscovery.discoverKeys(config, WawelAuth::debug);

        userListProviderBindingDAO = new SqliteUserListProviderBindingDAO(database);
        local = new LocalAuthService(
            stateDir,
            database,
            config,
            Tags.VERSION,
            id -> PacketHandler.sendToAll(new SkinInvalidatePacket(id)),
            WawelAuth::debug);
        AdminWebService adminWebService = new AdminWebService(
            config,
            local.userDAO,
            local.profileDAO,
            local.tokenDAO,
            local.inviteDAO,
            local.rateLimiter,
            local.textureFileStore);
        publicPageService = new PublicPageService(config);

        adminWebService.registerRoutes(local.getRouter());
        publicPageService.registerRoutes(local.getRouter());

        String publicKey = local.getKeyManager()
            .getPublicKeyBase64();
        WawelAuth.LOG.info(
            "WawelAuth server module started. Public key: {}...{}",
            publicKey.substring(0, 16),
            publicKey.substring(publicKey.length() - 8));
    }

    public static synchronized void start(File stateDir, File world, File root) {
        if (instance != null) {
            WawelAuth.LOG.warn("WawelServer already running, ignoring start()");
            return;
        }
        instance = new WawelServer(stateDir, world, root);
    }

    public static synchronized void stop() {
        if (instance == null) return;
        WawelAuth.LOG.info("Stopping WawelAuth server module...");
        instance.httpWorkerPool.shutdownNow();
        try {
            instance.database.close();
        } catch (Exception e) {
            WawelAuth.LOG.warn("Error closing database: {}", e.getMessage());
        }
        instance = null;
    }

    public static WawelServer instance() {
        return instance;
    }

    static ServerNames names() {
        WawelServer server = instance();
        return server == null ? null : server.names;
    }

    String factorKeyName() {
        return local.factorStore.activeKey()
            .getFileName()
            .toString();
    }

    void rotateFactorKey() {
        if (!rotatingFactorKey.compareAndSet(false, true))
            throw new IllegalStateException("Rotation already in progress");
        try {
            httpWorkerPool.execute(() -> {
                try {
                    local.factorStore.rotateKey();
                    WawelAuth.LOG.info(
                        "Rotated factor key to {}. Back up the new key and database. Previous key retained.",
                        factorKeyName());
                } catch (RuntimeException e) {
                    WawelAuth.LOG.error("Factor key rotation failed. Check the active key and database.", e);
                } finally {
                    rotatingFactorKey.set(false);
                }
            });
        } catch (RuntimeException e) {
            rotatingFactorKey.set(false);
            throw e;
        }
    }

    String previewNames() throws java.io.IOException {
        return LegacyNameMigration.preview(database, serverConfig, stateDir, world, root, LegacyStorageNames.rules());
    }

    public HttpRouter getRouter() {
        return local.getRouter();
    }

    public ExecutorService getHttpWorkerPool() {
        return httpWorkerPool;
    }

    public Map<String, Object> consumeLocalHasJoinedProfile(String username, String serverId, String ip) {
        return local.consumeLocalHasJoinedProfile(username, serverId, ip);
    }

    public ServerConfig getServerConfig() {
        return serverConfig;
    }

    public String getApiLocationHeaderValue() {
        String prefix = serverConfig.getApiRoutePrefix();
        return prefix.isEmpty() ? "/" : prefix;
    }

    public void refreshPublicPageCaches() {
        publicPageService.refreshAllCaches();
    }

    public KeyManager getKeyManager() {
        return local.getKeyManager();
    }

    public UserDAO getUserDAO() {
        return local.userDAO;
    }

    public ProfileDAO getProfileDAO() {
        return local.profileDAO;
    }

    public TokenDAO getTokenDAO() {
        return local.tokenDAO;
    }

    public InviteDAO getInviteDAO() {
        return local.inviteDAO;
    }

    public UserListProviderBindingDAO getUserListProviderBindingDAO() {
        return userListProviderBindingDAO;
    }

    /**
     * Executes the given action inside a database transaction.
     * Rolls back on any exception.
     */
    public void runInTransaction(Runnable action) {
        database.runInTransaction(action);
    }

    /**
     * Warns about configured addresses Java refuses with "illegal IPv4 address", naming the setting, not the address.
     */
    private static void warnAboutRefusedAddresses(ServerConfig config) {
        boolean found = AddressDiagnostics.warnIfRefused("server.json publicBaseUrl", config.getPublicBaseUrl());
        for (FallbackServer fallback : config.getFallbackServers()) {
            String source = "fallback-servers.json '" + fallback.getName() + "' ";
            found |= AddressDiagnostics.warnIfRefused(source + "apiRoot", fallback.getApiRoot());
            found |= AddressDiagnostics.warnIfRefused(source + "sessionServerUrl", fallback.getSessionServerUrl());
            found |= AddressDiagnostics.warnIfRefused(source + "accountUrl", fallback.getAccountUrl());
            found |= AddressDiagnostics.warnIfRefused(source + "servicesUrl", fallback.getServicesUrl());
        }
        if (found) {
            AddressDiagnostics.logEnvironment();
        }
    }

}
