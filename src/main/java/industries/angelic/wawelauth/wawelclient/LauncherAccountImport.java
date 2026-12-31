package industries.angelic.wawelauth.wawelclient;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.net.URI;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Session;

import com.google.gson.JsonObject;
import com.mojang.authlib.minecraft.MinecraftSessionService;
import com.mojang.authlib.yggdrasil.YggdrasilMinecraftSessionService;

import cpw.mods.fml.common.FMLCommonHandler;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.client.gui.AccountToast;
import industries.angelic.wawelauth.client.gui.GuiText;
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
            LauncherImportSuppression.suppress(candidate.getProviderName(), candidate.getProfileUuid());
        }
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
            boolean tokenAlreadyValidated = false;
            if (provider == null) {
                if (!AuthlibInjectorCompat.isActive()) {
                    WawelAuth.debug("[launcher-import] no provider and no authlib-injector, giving up");
                    return;
                }
                provider = probeProviderByTokenValidation(token);
                WawelAuth.debug("[launcher-import] probe result=" + (provider != null ? provider.getName() : "null"));
                if (provider == null) {
                    WawelAuth.debug("[launcher-import] no provider accepted the token");
                    return;
                }
                tokenAlreadyValidated = true;
            }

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
                if (!tokenAlreadyValidated) {
                    JsonObject validateBody = new JsonObject();
                    validateBody.addProperty("accessToken", token);
                    try {
                        httpClient.postJson(provider, provider.authUrl("/validate"), validateBody);
                    } catch (YggdrasilRequestException e) {
                        WawelAuth.debug("Launcher session token validation failed: " + e.getMessage());
                        return;
                    } catch (IOException | IllegalStateException e) {
                        WawelAuth.debug(
                            "Could not validate launcher session against " + provider.getName()
                                + ": "
                                + e.getMessage());
                        return;
                    }
                }
                profileUuid = parseSessionUuid(launcherSession.getPlayerID());
                username = launcherSession.getUsername();
            }

            WawelAuth.debug("[launcher-import] uuid=" + profileUuid + " username=" + username);
            if (profileUuid == null) {
                WawelAuth.debug("[launcher-import] no usable profile UUID");
                return;
            }

            ClientAccount existing = accountDAO.findByProviderAndProfile(provider.getName(), profileUuid);
            if (existing != null) {
                WawelAuth.debug("[launcher-import] account already exists, resyncing");
                resyncImportedAccount(existing, token, username);
                return;
            }

            if (LauncherImportSuppression.isSuppressed(provider.getName(), profileUuid)) {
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

            ClientAccount existing = accountDAO
                .findByProviderAndProfile(provider.getName(), candidate.getProfileUuid());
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
            AccountToast.show(
                () -> GuiText.tr("wawelauth.gui.launcher_import.toast_title", candidate.getUsername()),
                () -> GuiText.tr("wawelauth.gui.launcher_import.toast_text"),
                candidate.getProfileUuid(),
                candidate.getUsername(),
                provider,
                id);
        } catch (Exception e) {
            WawelAuth.LOG.warn("Failed to import launcher session: {}", e.getMessage());
        }
    }

    private void resyncImportedAccount(ClientAccount existing, String token, String username) {
        // Servers without a bound account join with the account the game was started with.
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
        String backendHost = detectLauncherAuthBackendHost();
        WawelAuth.debug("[launcher-import] detectLauncherAuthBackendHost=" + backendHost);
        if (backendHost == null) {
            if (AuthlibInjectorCompat.isActive()) {
                WawelAuth.debug("authlib-injector detected but backend host unknown, skipping Mojang default");
                return null;
            }
            return providerDAO.findByName(BuiltinProviders.MOJANG_PROVIDER_NAME);
        }
        boolean authlibInjectorActive = AuthlibInjectorCompat.isActive();
        for (ClientProvider provider : providerDAO.listAll()) {
            if (BuiltinProviders.isOfflineProvider(provider.getName())) {
                continue;
            }
            if (authlibInjectorActive && BuiltinProviders.isMojangProvider(provider.getName())) {
                continue;
            }
            if (hostMatches(backendHost, extractHost(provider.getApiRoot()))
                || hostMatches(backendHost, extractHost(provider.getAuthServerUrl()))
                || hostMatches(backendHost, extractHost(provider.getSessionServerUrl()))) {
                return provider;
            }
        }
        WawelAuth.debug("Launcher auth backend '" + backendHost + "' is not a configured provider, skipping import");
        return null;
    }

    private static String detectLauncherAuthBackendHost() {
        try {
            for (String arg : ManagementFactory.getRuntimeMXBean()
                .getInputArguments()) {
                if (arg == null) {
                    continue;
                }
                String lower = arg.toLowerCase();
                if (lower.startsWith("-javaagent:")
                    && (lower.contains("authlib-injector") || lower.contains("authlibinjector"))) {
                    int eq = arg.indexOf('=');
                    if (eq >= 0 && eq + 1 < arg.length()) {
                        String host = extractHost(
                            arg.substring(eq + 1)
                                .trim());
                        if (host != null) {
                            return host;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        // The modern authlib's host overrides, plus the camel-case spelling checked before.
        for (String key : new String[] { "minecraft.api.session.host", "minecraft.api.auth.host",
            "minecraft.api.account.host", "minecraft.api.services.host", "minecraft.api.authHost",
            "minecraft.api.accountsHost", "minecraft.api.sessionHost", "minecraft.api.servicesHost" }) {
            String value = System.getProperty(key);
            if (value != null) {
                WawelAuth.debug("[launcher-import] system property " + key + "=" + value);
            }
            String host = extractHost(value);
            if (host != null) {
                return host;
            }
        }
        return authlibSessionHost();
    }

    /**
     * The session server the loaded authlib talks to, when it isn't Mojang's: some launchers ship an authlib with
     * another provider's addresses in it instead of using authlib-injector. Ely.by's authlib 1.5 keeps the address in
     * a static {@code BASE_URL}; the modern one Legacy Launcher puts on 1.7.10 keeps it on the session service.
     */
    private static String authlibSessionHost() {
        String url = stringField(YggdrasilMinecraftSessionService.class, null, "BASE_URL");
        if (url == null) {
            try {
                MinecraftSessionService service = Minecraft.getMinecraft()
                    .func_152347_ac();
                if (service instanceof YggdrasilMinecraftSessionService) {
                    url = stringField(YggdrasilMinecraftSessionService.class, service, "baseUrl");
                }
            } catch (RuntimeException | LinkageError ignored) {}
        }
        String host = extractHost(url);
        WawelAuth.debug("[launcher-import] authlib session host=" + host);
        return host == null || host.equals("sessionserver.mojang.com") ? null : host;
    }

    private static String stringField(Class<?> owner, Object target, String name) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            Object value = field.get(target);
            return value instanceof String ? (String) value : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    /**
     * Whether a provider's host belongs to the launcher's auth backend: the same host, or one under it, as for
     * authlib-injector's short form {@code ely.by} and Ely.by's {@code account.ely.by}.
     */
    private static boolean hostMatches(String backendHost, String providerHost) {
        return providerHost != null && (providerHost.equals(backendHost) || providerHost.endsWith("." + backendHost));
    }

    private ClientProvider probeProviderByTokenValidation(String token) {
        for (ClientProvider provider : providerDAO.listAll()) {
            if (BuiltinProviders.isOfflineProvider(provider.getName())
                || BuiltinProviders.isMojangProvider(provider.getName())) {
                continue;
            }
            JsonObject validateBody = new JsonObject();
            validateBody.addProperty("accessToken", token);
            try {
                httpClient.postJson(provider, provider.authUrl("/validate"), validateBody);
                WawelAuth.debug("Token accepted by provider '" + provider.getName() + "'");
                return provider;
            } catch (Exception ignored) {}
        }
        return null;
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

    private static String extractHost(String rawUrl) {
        if (rawUrl == null || rawUrl.trim()
            .isEmpty()) {
            return null;
        }
        try {
            String url = rawUrl.trim();
            // authlib-injector also takes a bare host, such as ely.by.
            String host = new URI(url.contains("://") ? url : "https://" + url).getHost();
            return host != null ? host.toLowerCase() : null;
        } catch (Exception e) {
            return null;
        }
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

    public static final class Candidate {

        private final String providerName;
        private final UUID profileUuid;
        private final String username;
        private final String token;

        private Candidate(String providerName, UUID profileUuid, String username, String token) {
            this.providerName = providerName;
            this.profileUuid = profileUuid;
            this.username = username;
            this.token = token;
        }

        public String getProviderName() {
            return providerName;
        }

        public UUID getProfileUuid() {
            return profileUuid;
        }

        public String getUsername() {
            return username;
        }

        private String getToken() {
            return token;
        }
    }
}
