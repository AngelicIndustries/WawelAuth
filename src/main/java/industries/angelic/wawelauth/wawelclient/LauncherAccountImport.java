package industries.angelic.wawelauth.wawelclient;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import net.minecraft.util.Session;

import com.google.gson.JsonObject;

import cpw.mods.fml.common.FMLCommonHandler;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.client.gui.LauncherImportPrompt;
import industries.angelic.wawelauth.client.gui.LauncherImportPromptHandler;
import industries.angelic.wawelauth.compat.authlibinjector.AuthlibInjectorCompat;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilHttpClient;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilRequestException;
import industries.angelic.wawelauth.wawelclient.oauth.MicrosoftOAuthClient;
import industries.angelic.wawelauth.wawelclient.storage.ClientAccountDAO;
import industries.angelic.wawelauth.wawelclient.storage.ClientProviderDAO;
import industries.angelic.wawelauth.wawelcore.data.UuidUtil;

/**
 * Detects a usable launcher session and offers to import it into WawelAuth.
 *
 * <p>
 * This integration is omitted from privacy-restricted distribution builds.
 */
public final class LauncherAccountImport {

    private static LauncherAccountImport instance;

    private final YggdrasilHttpClient httpClient;
    private final ClientProviderDAO providerDAO;
    private final ClientAccountDAO accountDAO;
    private final AccountManager accountManager;
    private final SessionBridge sessionBridge;
    private final Session launcherSession;
    private final ExecutorService executor;
    private final LauncherImportPromptHandler promptHandler;

    private volatile Candidate pendingImport;

    private LauncherAccountImport(YggdrasilHttpClient httpClient, ClientProviderDAO providerDAO,
        ClientAccountDAO accountDAO, AccountManager accountManager, SessionBridge sessionBridge,
        Session launcherSession) {
        this.httpClient = httpClient;
        this.providerDAO = providerDAO;
        this.accountDAO = accountDAO;
        this.accountManager = accountManager;
        this.sessionBridge = sessionBridge;
        this.launcherSession = launcherSession;
        this.executor = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "WawelAuth-LauncherImport");
            thread.setDaemon(true);
            return thread;
        });
        this.promptHandler = new LauncherImportPromptHandler();
    }

    public static synchronized void start(YggdrasilHttpClient httpClient, ClientProviderDAO providerDAO,
        ClientAccountDAO accountDAO, AccountManager accountManager, SessionBridge sessionBridge,
        Session launcherSession) {
        if (instance != null) {
            return;
        }
        LauncherAccountImport created = new LauncherAccountImport(
            httpClient,
            providerDAO,
            accountDAO,
            accountManager,
            sessionBridge,
            launcherSession);
        instance = created;
        FMLCommonHandler.instance()
            .bus()
            .register(created.promptHandler);
        created.executor.submit(created::inspectLauncherSession);
    }

    public static synchronized void stop() {
        LauncherAccountImport current = instance;
        instance = null;
        if (current == null) {
            return;
        }
        FMLCommonHandler.instance()
            .bus()
            .unregister(current.promptHandler);
        current.pendingImport = null;
        current.executor.shutdownNow();
    }

    public static synchronized LauncherAccountImport instance() {
        return instance;
    }

    public Candidate getPendingImport() {
        return pendingImport;
    }

    public void confirmImport() {
        Candidate candidate = pendingImport;
        pendingImport = null;
        if (candidate != null) {
            executor.submit(() -> createImportedAccount(candidate));
        }
    }

    public void declineImport() {
        pendingImport = null;
    }

    public void suppressImport() {
        Candidate candidate = pendingImport;
        pendingImport = null;
        if (candidate != null) {
            candidate.suppress(directory());
        }
    }

    private static java.io.File directory() {
        return AccountStore.dataDirectory(
            industries.angelic.wawelauth.Config.getDataConfigDir(),
            industries.angelic.wawelauth.Config.local());
    }

    private void inspectLauncherSession() {
        try {
            String token = launcherSession != null ? launcherSession.getToken() : null;

            WawelAuth.debug(
                "[launcher-import] session user=" + (launcherSession != null ? launcherSession.getUsername() : "")
                    + " hasToken="
                    + (token != null && !token.isEmpty()));

            if (!isUsableLauncherSession(launcherSession)) {
                WawelAuth.debug("[launcher-import] token not usable, skipping");
                return;
            }

            WawelAuth.debug("[launcher-import] authlib-injector active=" + AuthlibInjectorCompat.isActive());

            ClientProvider provider = resolveLauncherSessionProvider();
            WawelAuth.debug("[launcher-import] resolved provider=" + (provider != null ? provider.getName() : "null"));
            if (provider == null) return;
            UUID profileUuid;
            String username;
            if (BuiltinProviders.isMojangProvider(provider.getName())) {
                MicrosoftOAuthClient.MinecraftProfile profile;
                try {
                    profile = new MicrosoftOAuthClient().fetchMinecraftProfile(token, provider);
                } catch (IOException e) {
                    WawelAuth.debug("Microsoft launcher token validation failed: " + e.getMessage());
                    return;
                }
                profileUuid = profile.getUuid();
                username = profile.getName();
            } else {
                JsonObject validateBody = new JsonObject();
                validateBody.addProperty("accessToken", token);
                try {
                    httpClient.postJson(provider, provider.authUrl("/validate"), validateBody);
                } catch (YggdrasilRequestException e) {
                    WawelAuth.debug("Launcher session token validation failed: " + e.getMessage());
                    return;
                } catch (IOException | IllegalStateException e) {
                    WawelAuth.debug(
                        "Could not validate launcher session against " + provider.getName() + ": " + e.getMessage());
                    return;
                }
                profileUuid = parseSessionUuid(launcherSession.getPlayerID());
                username = launcherSession.getUsername();
            }

            WawelAuth.debug("[launcher-import] uuid=" + profileUuid + " username=" + username);
            if (profileUuid == null) {
                WawelAuth.debug("[launcher-import] no usable profile UUID");
                return;
            }

            LauncherImportProfile profile = new LauncherImportProfile(provider.getName(), profileUuid, username);
            ClientAccount existing = profile.existing(accountDAO);
            if (existing != null) {
                WawelAuth.debug("[launcher-import] account already exists, resyncing");
                resyncImportedAccount(existing, token, username);
                return;
            }

            if (profile.suppressed(directory())) {
                WawelAuth.debug("[launcher-import] suppressed, skipping");
                return;
            }

            Candidate candidate = new Candidate(provider.getName(), profileUuid, username, token);
            if (LauncherImportConfig.importWithoutAsking) {
                WawelAuth.debug("[launcher-import] importing '" + username + "' without asking");
                createImportedAccount(candidate);
                return;
            }
            pendingImport = candidate;
            WawelAuth.debug("[launcher-import] pending import created for '" + username + "'");
        } catch (Exception e) {
            WawelAuth.LOG.warn("Failed to inspect launcher session: {}", e.getMessage());
        }
    }

    private void createImportedAccount(Candidate candidate) {
        try {
            ClientProvider provider = providerDAO.findByName(candidate.getProviderName());
            if (provider == null) {
                WawelAuth.LOG.warn(
                    "Cannot import launcher session: provider '{}' no longer exists",
                    candidate.getProviderName());
                return;
            }

            ClientAccount existing = candidate.existing(accountDAO);
            if (existing != null) {
                resyncImportedAccount(existing, candidate.getToken(), candidate.getUsername());
                return;
            }

            long now = System.currentTimeMillis();
            ClientAccount account = new ClientAccount();
            account.setProviderName(provider.getName());
            account.setUserUuid(UuidUtil.toUnsigned(candidate.getProfileUuid()));
            account.setProfileUuid(candidate.getProfileUuid());
            account.setProfileName(candidate.getUsername());
            account.setAccessToken(candidate.getToken());
            account.setClientToken(null);
            account.setStatus(AccountStatus.VALID);
            account.setConsecutiveFailures(0);
            account.setCreatedAt(now);
            account.setLastValidatedAt(now);
            account.setTokenIssuedAt(now);

            long id = accountDAO.create(account);
            account.setId(id);
            accountManager.cacheStatus(id, AccountStatus.VALID);
            sessionBridge.setDefaultAccountId(id);

            WawelAuth.LOG
                .info("Imported launcher session as {} account: {}", provider.getName(), candidate.getUsername());
            LauncherImportPrompt.imported(candidate, provider, id);
        } catch (Exception e) {
            WawelAuth.LOG.warn("Failed to import launcher session: {}", e.getMessage());
        }
    }

    private void resyncImportedAccount(ClientAccount existing, String token, String username) {
        sessionBridge.setDefaultAccountId(existing.getId());
        accountManager.withTokenLock(existing.getId(), () -> {
            ClientAccount account = accountDAO.findById(existing.getId());
            if (account == null) {
                return;
            }
            if (account.ownsSession()) {
                WawelAuth.debug("Account '" + username + "' is WawelAuth-managed, leaving launcher session untouched");
                return;
            }
            long now = System.currentTimeMillis();
            account.setAccessToken(token);
            account.setStatus(AccountStatus.VALID);
            account.setConsecutiveFailures(0);
            account.setLastValidatedAt(now);
            account.setTokenIssuedAt(now);
            account.setLastError(null);
            accountDAO.update(account);
            accountManager.cacheStatus(account.getId(), AccountStatus.VALID);
            WawelAuth.LOG.info("Re-synced imported account from launcher session: {}", username);
        });
    }

    private ClientProvider resolveLauncherSessionProvider() {
        String backendHost = LegacyLauncherProvider.host();
        WawelAuth.debug("[launcher-import] detectLauncherAuthBackendHost=" + backendHost);
        if (backendHost == null) {
            if (AuthlibInjectorCompat.isActive()) {
                WawelAuth.debug("authlib-injector detected but backend host unknown, skipping Mojang default");
                return null;
            }
            return providerDAO.findByName(BuiltinProviders.MOJANG_PROVIDER_NAME);
        }
        ClientProvider match = null;
        for (ClientProvider provider : providerDAO.listAll()) {
            if (BuiltinProviders.isOfflineProvider(provider.getName())
                || (AuthlibInjectorCompat.isActive() && BuiltinProviders.isMojangProvider(provider.getName()))
                || !LauncherProvider.matches(backendHost, provider)) continue;
            if (match != null) return null;
            match = provider;
        }
        return match;
    }

    private static boolean isUsableLauncherSession(Session session) {
        if (session == null) {
            return false;
        }
        String token = session.getToken();
        return token != null && !token.isEmpty()
            && !"NotValid".equals(token)
            && !"0".equals(token)
            && !"FML".equals(token);
    }

    private static UUID parseSessionUuid(String playerId) {
        if (playerId == null || playerId.trim()
            .isEmpty()) {
            return null;
        }
        try {
            return UUID.fromString(playerId);
        } catch (IllegalArgumentException e) {
            try {
                return UuidUtil.fromUnsigned(playerId);
            } catch (Exception ignored) {
                return null;
            }
        }
    }

    public static final class Candidate extends LauncherImportProfile {

        private final String token;

        private Candidate(String providerName, UUID profileUuid, String username, String token) {
            super(providerName, profileUuid, username);
            this.token = token;
        }

        private String getToken() {
            return token;
        }
    }
}
