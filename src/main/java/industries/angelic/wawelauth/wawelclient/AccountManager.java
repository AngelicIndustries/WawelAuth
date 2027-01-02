package industries.angelic.wawelauth.wawelclient;

import java.io.File;
import java.io.IOException;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Function;

import com.google.gson.JsonObject;

import industries.angelic.wawelauth.client.auth.LoginStep;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilHttpClient;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilRequestException;
import industries.angelic.wawelauth.wawelclient.oauth.DeviceOAuthClient;
import industries.angelic.wawelauth.wawelclient.oauth.MicrosoftOAuthClient;
import industries.angelic.wawelauth.wawelclient.oauth.ProviderOAuthClients;
import industries.angelic.wawelauth.wawelclient.platform.ClientPlatform;
import industries.angelic.wawelauth.wawelclient.storage.ClientAccountDAO;
import industries.angelic.wawelauth.wawelclient.storage.ClientProviderDAO;
import industries.angelic.wawelauth.wawelcore.WawelCore;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;
import industries.angelic.wawelauth.wawelcore.data.SkinModel;
import industries.angelic.wawelauth.wawelcore.data.TextureType;
import industries.angelic.wawelauth.wawelcore.data.UuidUtil;
import industries.angelic.wawelauth.wawelcore.util.StringUtil;

/**
 * Core service managing client-side accounts and their token lifecycle.
 * <p>
 * Coordinates login, storage and background validation. Protocol handlers update the account under its lock.
 * <p>
 * All network-touching methods return {@link CompletableFuture} and run on
 * a background thread. Synchronous methods (local DB only) are safe to call
 * from any thread.
 */
public class AccountManager {

    private static final long STALE_THRESHOLD_MS = 25 * 60_000; // 25 minutes
    private static final long CHECK_INTERVAL_SECONDS = 60;
    private static final long UNVERIFIED_RETRY_INTERVAL_MS = 30_000; // retry quickly after offline startup
    private static final long STATUS_STORAGE_SYNC_INTERVAL_MS = 5_000;

    private final ClientAccountDAO accountDAO;
    private final ClientProviderDAO providerDAO;
    private final YggdrasilHttpClient httpClient;
    private ProviderRegistry registry;
    private final YggdrasilSession yggdrasil;
    private final OAuthSession microsoft;
    private final Function<String, DeviceOAuthClient> providerOAuth;
    private final ScheduledExecutorService scheduler;

    /**
     * In-memory account status cache. Render code goes through getAccountStatus(),
     * which can throttle-sync stale entries from the shared database.
     */
    private final ConcurrentHashMap<Long, AccountStatus> statusCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Long> statusStorageSyncAt = new ConcurrentHashMap<>();

    /**
     * Per-account locks serializing token mutation so the background refresh
     * scheduler and an interactive login worker cannot clobber each other's
     * token writes for the same account.
     */
    private final ConcurrentHashMap<Long, ReentrantLock> accountTokenLocks = new ConcurrentHashMap<>();

    /** Which textures each account may upload, as its provider last said; see {@link #getUploadSupport}. */
    private final ConcurrentHashMap<Long, TextureUploadSupport> uploadSupport = new ConcurrentHashMap<>();
    private final java.util.Set<Long> uploadSupportAsked = ConcurrentHashMap.newKeySet();

    public AccountManager(ClientAccountDAO accountDAO, ClientProviderDAO providerDAO, YggdrasilHttpClient httpClient) {

        this(accountDAO, providerDAO, httpClient, new MicrosoftOAuthClient(), ProviderOAuthClients::resolve);
    }

    AccountManager(ClientAccountDAO accountDAO, ClientProviderDAO providerDAO, YggdrasilHttpClient httpClient,
        MicrosoftOAuthClient microsoft, Function<String, DeviceOAuthClient> providerOAuth) {
        this.accountDAO = accountDAO;
        this.providerDAO = providerDAO;
        this.httpClient = httpClient;
        this.yggdrasil = new YggdrasilSession(httpClient);
        this.microsoft = new OAuthSession.Microsoft(microsoft);
        this.providerOAuth = providerOAuth;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "WawelAuth-TokenRefresh");
            t.setDaemon(true);
            return t;
        });
    }

    /**
     * Start background token refresh. Called once from WawelClient.
     */
    public void startBackgroundRefresh() {
        // Immediate: validate all accounts
        scheduler.submit(this::validateAllAccounts);
        // Periodic: check every 60 seconds
        scheduler
            .scheduleAtFixedRate(this::periodicCheck, CHECK_INTERVAL_SECONDS, CHECK_INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    /**
     * Stop background refresh. Called from WawelClient.stop().
     */
    public void shutdown() {
        scheduler.shutdown();
        try {
            if (!scheduler.awaitTermination(5, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
        } catch (InterruptedException e) {
            scheduler.shutdownNow();
            Thread.currentThread()
                .interrupt();
        }
    }

    // =========================================================================
    // Async public API (network-touching)
    // =========================================================================

    /**
     * Authenticate a new account against a provider.
     * Runs on the background thread.
     *
     * @param providerName which provider to authenticate against
     * @param username     login username
     * @param password     login password
     * @return future resolving to the created/updated account
     */
    public CompletableFuture<ClientAccount> authenticate(String providerName, String username, String password) {
        CompletableFuture<ClientAccount> future = new CompletableFuture<>();
        scheduler.submit(() -> {
            try {
                ClientProvider provider = requireProvider(providerName);
                EnumSet<LoginMethod> methods = loginMethods(provider.getName());
                if (methods.contains(LoginMethod.OFFLINE)) {
                    future.complete(saveLogin(OfflineAccount.create(username), LoginMethod.OFFLINE));
                } else if (methods.contains(LoginMethod.PASSWORD)) {
                    future.complete(saveLogin(yggdrasil.login(provider, username, password), LoginMethod.PASSWORD));
                } else {
                    throw new IllegalArgumentException("Password login is unavailable for this provider.");
                }
            } catch (Exception e) {
                future.completeExceptionally(e);
            }
        });
        return future;
    }

    /**
     * Register a new account on a custom provider.
     * <p>
     * This is a WawelAuth extension endpoint (not Yggdrasil standard):
     * POST /api/wawelauth/register
     */
    public CompletableFuture<Void> register(String providerName, String username, String password, String inviteToken) {
        CompletableFuture<Void> future = new CompletableFuture<>();
        scheduler.submit(() -> {
            try {
                doRegister(providerName, username, password, inviteToken);
                future.complete(null);
            } catch (Exception e) {
                future.completeExceptionally(e);
            }
        });
        return future;
    }

    /**
     * Change password for a WawelAuth-managed account.
     * <p>
     * This is a WawelAuth extension endpoint:
     * POST /api/wawelauth/change-password
     */
    public CompletableFuture<Void> changePassword(long accountId, String currentPassword, String newPassword) {
        return changePassword(accountId, currentPassword, newPassword, null);
    }

    public CompletableFuture<Void> changePassword(long accountId, String currentPassword, String newPassword,
        String code) {
        CompletableFuture<Void> future = new CompletableFuture<>();
        scheduler.submit(() -> {
            try {
                ClientAccount account = accountDAO.findById(accountId);
                if (account == null) {
                    throw new IllegalArgumentException("Account not found: " + accountId);
                }
                doChangePassword(account, currentPassword, newPassword, code);
                future.complete(null);
            } catch (Exception e) {
                future.completeExceptionally(e);
            }
        });
        return future;
    }

    /**
     * Delete a WawelAuth-managed account on the provider (self-service).
     * <p>
     * This is a WawelAuth extension endpoint:
     * POST /api/wawelauth/delete-account
     */
    public CompletableFuture<Void> deleteWawelAuthAccount(long accountId, String currentPassword) {
        return deleteWawelAuthAccount(accountId, currentPassword, null);
    }

    public CompletableFuture<Void> deleteWawelAuthAccount(long accountId, String currentPassword, String code) {
        CompletableFuture<Void> future = new CompletableFuture<>();
        scheduler.submit(() -> {
            try {
                ClientAccount account = accountDAO.findById(accountId);
                if (account == null) {
                    throw new IllegalArgumentException("Account not found: " + accountId);
                }
                doDeleteWawelAuthAccount(account, currentPassword, code);
                future.complete(null);
            } catch (Exception e) {
                future.completeExceptionally(e);
            }
        });
        return future;
    }

    /**
     * Which textures this account may upload, and so clear: offline and Microsoft accounts' right away, others' once
     * their provider has answered. Null until then; asking starts on the first call.
     */
    public TextureUploadSupport getUploadSupport(long accountId, String providerName) {
        TextureUploadSupport known = peekUploadSupport(accountId, providerName);
        if (known == null) refreshUploadSupport(accountId);
        return known;
    }

    /** A widget may read the current profile rights without starting a request. */
    public TextureUploadSupport peekUploadSupport(long accountId, String providerName) {
        if (BuiltinProviders.isOfflineProvider(providerName)) return TextureUploadSupport.ALL;
        if (BuiltinProviders.isMojangProvider(providerName)) return TextureUploadSupport.SKIN_ONLY;
        return uploadSupport.get(accountId);
    }

    /**
     * Asks the account's provider again which textures it may upload, as when the account is picked; the last answer
     * stays until the new one arrives. One question per account at a time.
     */
    public void refreshUploadSupport(long accountId) {
        if (!uploadSupportAsked.add(accountId)) return;
        scheduler.submit(() -> {
            try {
                ClientAccount account = accountDAO.findById(accountId);
                if (account != null) fetchUploadSupport(account, providerDAO.findByName(account.getProviderName()));
            } catch (Exception e) {
                // Until the account is picked again, nothing to upload: a provider that can't answer can't take one.
                ClientPlatform
                    .debug("Couldn't ask which textures account " + accountId + " may upload: " + e.getMessage());
                uploadSupport.put(accountId, TextureUploadSupport.NONE);
            } finally {
                uploadSupportAsked.remove(accountId);
            }
        });
    }

    private TextureUploadSupport fetchUploadSupport(ClientAccount account, ClientProvider provider)
        throws IOException, YggdrasilRequestException {
        String providerName = account.getProviderName();
        if (BuiltinProviders.isOfflineProvider(providerName)) return TextureUploadSupport.ALL;
        if (BuiltinProviders.isMojangProvider(providerName)) return TextureUploadSupport.SKIN_ONLY;
        TextureUploadSupport support = TextureUploadSupport.NONE;
        if (provider != null && account.getProfileUuid() != null && provider.getSessionServerUrl() != null) {
            support = TextureUploadSupport
                .fromProfile(ProviderProfiles.fetch(httpClient, provider, account.getProfileUuid(), false));
        }
        uploadSupport.put(account.getId(), support);
        return support;
    }

    /**
     * Whether the cape creator can give an account its cape: offline accounts always can; others when their profile may
     * upload capes ({@link #getUploadSupport}), on a Wawel Auth server within the limits its metadata tells. Other
     * servers, such as Drasl, don't tell theirs, and say themselves if they refuse the cape.
     */
    public CompletableFuture<CapeUploadInfo> probeCapeUpload(long accountId) {
        CompletableFuture<CapeUploadInfo> future = new CompletableFuture<>();
        scheduler.submit(() -> {
            try {
                future.complete(doProbeCapeUpload(accountId));
            } catch (Exception e) {
                ClientPlatform.debug("Cape upload probe failed for account " + accountId + ": " + e.getMessage());
                future.complete(CapeUploadInfo.unavailable("wawelauth.gui.cape_creator.upload_unknown"));
            }
        });
        return future;
    }

    private CapeUploadInfo doProbeCapeUpload(long accountId) throws IOException, YggdrasilRequestException {
        ClientAccount account = getAccount(accountId);
        if (account == null) {
            return CapeUploadInfo.unavailable("wawelauth.gui.common.no_account_selected");
        }
        if (BuiltinProviders.isOfflineProvider(account.getProviderName())) {
            return CapeUploadInfo.offline();
        }
        ClientProvider provider = providerDAO.findByName(account.getProviderName());
        if (provider == null) {
            return CapeUploadInfo.unavailable("wawelauth.gui.cape_creator.upload_unsupported");
        }
        if (!AccountActionPolicy.uploads(provider, TextureUploadSupport.CAPE_ONLY)
            .cape()) {
            return CapeUploadInfo.unavailable("wawelauth.gui.cape_creator.upload_disabled");
        }
        if (!fetchUploadSupport(account, provider).cape()) {
            return CapeUploadInfo.unavailable("wawelauth.gui.cape_creator.upload_unsupported");
        }

        JsonObject metadata = httpClient.getJson(provider, resolveMetadataBase(provider));
        JsonObject meta = metadata != null && metadata.has("meta")
            && metadata.get("meta")
                .isJsonObject() ? metadata.getAsJsonObject("meta") : null;
        String implementation = meta != null && meta.has("implementationName")
            && meta.get("implementationName")
                .isJsonPrimitive() ? meta.get("implementationName")
                    .getAsString() : null;
        if (implementation == null || !WawelCore.NAME.equalsIgnoreCase(implementation.trim())) {
            return CapeUploadInfo.otherServer();
        }
        JsonObject textures = meta.has("wawelauth") && meta.get("wawelauth")
            .isJsonObject()
            && meta.getAsJsonObject("wawelauth")
                .has("textures")
            && meta.getAsJsonObject("wawelauth")
                .get("textures")
                .isJsonObject() ? meta.getAsJsonObject("wawelauth")
                    .getAsJsonObject("textures") : new JsonObject();

        return CapeUploadInfo.server(
            jsonBoolean(textures, "allowAnimatedCapes"),
            jsonInt(textures, "maxCapeWidth"),
            jsonInt(textures, "maxCapeHeight"),
            jsonInt(textures, "maxFileSizeBytes"),
            jsonInt(textures, "maxCapeFrameCount"),
            jsonInt(textures, "maxAnimatedCapeFileSizeBytes"),
            jsonStrings(textures, "animatedCapeFormats").contains("apng"));
    }

    private static java.util.List<String> jsonStrings(JsonObject object, String key) {
        java.util.List<String> values = new java.util.ArrayList<>();
        try {
            if (object.has(key) && object.get(key)
                .isJsonArray()) {
                for (com.google.gson.JsonElement element : object.getAsJsonArray(key)) {
                    values.add(
                        element.getAsString()
                            .toLowerCase(java.util.Locale.ROOT));
                }
            }
        } catch (RuntimeException ignored) {
            // A malformed list counts as none.
        }
        return values;
    }

    private static Boolean jsonBoolean(JsonObject object, String key) {
        try {
            return object.has(key) ? object.get(key)
                .getAsBoolean() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Integer jsonInt(JsonObject object, String key) {
        try {
            return object.has(key) ? object.get(key)
                .getAsInt() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    public CompletableFuture<AccountActions> probeAccountActions(String providerName) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return discoverAccountActions(providerDAO.findByName(providerName));
            } catch (Exception e) {
                ClientPlatform.debug("Account action probe failed for '" + providerName + "': " + e.getMessage());
                return AccountActions.FAILED;
            }
        }, scheduler);
    }

    public CompletableFuture<Boolean> probeSupportsWawelRegister(String providerName) {
        return probeAccountActions(providerName).thenApply(AccountActions::canRegister);
    }

    /**
     * Authenticate a Microsoft-backed Mojang account via browser OAuth.
     * Uses a dedicated worker so the refresh scheduler thread is not blocked
     * while waiting for user interaction in the browser.
     */
    public CompletableFuture<ClientAccount> authenticateMicrosoft(String providerName, Consumer<String> statusSink) {
        return interactiveLogin(LoginMethod.MICROSOFT, providerName, null, statusSink, null);
    }

    public CompletableFuture<ClientAccount> authenticateOAuth(String providerName, String loginHint,
        Consumer<String> statusSink) {
        return authenticateOAuth(providerName, loginHint, statusSink, null);
    }

    public CompletableFuture<ClientAccount> authenticateOAuth(String providerName, String loginHint,
        Consumer<String> statusSink, Consumer<String> deviceCodeSink) {
        return interactiveLogin(LoginMethod.OAUTH, providerName, loginHint, statusSink, deviceCodeSink);
    }

    private CompletableFuture<ClientAccount> interactiveLogin(LoginMethod method, String providerName, String hint,
        Consumer<String> status, Consumer<String> deviceCode) {
        CompletableFuture<ClientAccount> future = new CompletableFuture<>();
        Thread worker = new Thread(() -> {
            try {
                ClientProvider provider = applyRuntimeProviderOverrides(requireProvider(providerName));
                OAuthSession session = interactiveSession(method, provider);
                if (session == null) {
                    throw new IllegalArgumentException(
                        method + " login is not supported for provider: " + providerName);
                }
                ClientAccount account = new ClientAccount();
                account.setProviderName(providerName);
                session.login(
                    provider,
                    account,
                    hint,
                    status != null ? status : s -> {},
                    deviceCode != null ? deviceCode : s -> {});
                future.complete(saveLogin(account, method));
            } catch (Exception e) {
                future.completeExceptionally(e);
            }
        }, method == LoginMethod.MICROSOFT ? "WawelAuth-MicrosoftLogin" : "WawelAuth-ProviderOAuthLogin");
        worker.setDaemon(true);
        worker.start();
        return future;
    }

    /**
     * Manually refresh a specific account's token.
     * Runs on the background thread.
     */
    public CompletableFuture<AccountStatus> refreshAccount(long id) {
        CompletableFuture<AccountStatus> future = new CompletableFuture<>();
        scheduler.submit(() -> {
            try {
                future.complete(validateOrRefresh(id, null).getStatus());
            } catch (Exception e) {
                future.completeExceptionally(e);
            }
        });
        return future;
    }

    /**
     * Remove an account. Attempts to invalidate the token on the server first,
     * then deletes locally regardless.
     * Runs on the background thread.
     */
    public CompletableFuture<Void> removeAccount(long id) {
        CompletableFuture<Void> future = new CompletableFuture<>();
        scheduler.submit(() -> {
            try {
                ClientAccount account = accountDAO.findById(id);
                if (account == null) {
                    future.completeExceptionally(new IllegalArgumentException("Account not found: " + id));
                    return;
                }

                // Best-effort invalidation on the server, unless the session is the launcher's
                try {
                    ClientProvider provider = providerDAO.findByName(account.getProviderName());
                    if (provider != null && account.invalidateOnRemoval()) {
                        yggdrasil.invalidate(provider, account);
                    }
                } catch (Exception e) {
                    ClientPlatform.debug("Failed to invalidate token on server (non-fatal): " + e.getMessage());
                }

                accountDAO.delete(id);
                statusCache.remove(id);
                statusStorageSyncAt.remove(id);
                future.complete(null);
            } catch (Exception e) {
                future.completeExceptionally(e);
            }
        });
        return future;
    }

    /**
     * Delete (reset) skin and cape textures for an account profile.
     */
    public CompletableFuture<String> deleteTextures(long accountId) {
        CompletableFuture<String> future = new CompletableFuture<>();
        scheduler.submit(() -> {
            try {
                ClientAccount account = accountDAO.findById(accountId);
                if (account == null) {
                    throw new IllegalArgumentException("Account not found: " + accountId);
                }
                String result = doDeleteTextures(account);
                future.complete(result);
            } catch (Exception e) {
                future.completeExceptionally(e);
            }
        });
        return future;
    }

    /**
     * Delete (reset) one texture type for an account profile.
     */
    public CompletableFuture<String> deleteTexture(long accountId, TextureType textureType) {
        CompletableFuture<String> future = new CompletableFuture<>();
        scheduler.submit(() -> {
            try {
                ClientAccount account = accountDAO.findById(accountId);
                if (account == null) {
                    throw new IllegalArgumentException("Account not found: " + accountId);
                }
                String result = doDeleteTexture(account, textureType);
                future.complete(result);
            } catch (Exception e) {
                future.completeExceptionally(e);
            }
        });
        return future;
    }

    /**
     * Upload skin/cape files for an account profile.
     *
     * @param skinSlim whether skin should be uploaded as slim model (ignored if no skin is uploaded)
     */
    public CompletableFuture<String> uploadTextures(long accountId, File skinFile, File capeFile, boolean skinSlim) {
        CompletableFuture<String> future = new CompletableFuture<>();
        scheduler.submit(() -> {
            try {
                ClientAccount account = accountDAO.findById(accountId);
                if (account == null) {
                    throw new IllegalArgumentException("Account not found: " + accountId);
                }
                String result = doUploadTextures(account, skinFile, capeFile, skinSlim);
                future.complete(result);
            } catch (Exception e) {
                future.completeExceptionally(e);
            }
        });
        return future;
    }

    /**
     * Upload one texture type for an account profile.
     *
     * @param skinSlim whether skin should be uploaded as slim model (ignored for non-skin uploads)
     */
    public CompletableFuture<String> uploadTexture(long accountId, TextureType textureType, File file,
        boolean skinSlim) {
        CompletableFuture<String> future = new CompletableFuture<>();
        scheduler.submit(() -> {
            try {
                ClientAccount account = accountDAO.findById(accountId);
                if (account == null) {
                    throw new IllegalArgumentException("Account not found: " + accountId);
                }
                String result = doUploadTexture(account, textureType, file, skinSlim);
                future.complete(result);
            } catch (Exception e) {
                future.completeExceptionally(e);
            }
        });
        return future;
    }

    public String applyOfflineTextures(long accountId, File skinFile, File capeFile, boolean skinSlim)
        throws IOException {
        ClientAccount account = accountDAO.findById(accountId);
        if (account == null) {
            throw new IllegalArgumentException("Account not found: " + accountId);
        }
        if (!BuiltinProviders.isOfflineProvider(account.getProviderName())) {
            throw new IllegalArgumentException("Account is not an offline account: " + accountId);
        }
        return doUploadOfflineTextures(account, skinFile, capeFile, skinSlim);
    }

    public String resetOfflineTextures(long accountId) {
        ClientAccount account = accountDAO.findById(accountId);
        if (account == null) {
            throw new IllegalArgumentException("Account not found: " + accountId);
        }
        if (!BuiltinProviders.isOfflineProvider(account.getProviderName())) {
            throw new IllegalArgumentException("Account is not an offline account: " + accountId);
        }
        return doDeleteOfflineTextures(account);
    }

    // =========================================================================
    // Synchronous public API (no network)
    // =========================================================================

    public List<ClientAccount> listAccounts() {
        return accountDAO.listAll();
    }

    public List<ClientAccount> listAccounts(String providerName) {
        return accountDAO.findByProvider(providerName);
    }

    public ClientAccount getAccount(long id) {
        return accountDAO.findById(id);
    }

    /**
     * Get the usable access token for an account.
     * Currently a plain pass-through; would add decryption if token-at-rest
     * encryption is added later.
     * Synchronous: no network, local DB read only.
     */
    public String getUsableAccessToken(ClientAccount account) {
        return account.getAccessToken();
    }

    /**
     * Get the cached account status. Stale negative states are opportunistically
     * re-read from storage so another running instance can repair this cache.
     *
     * @return the cached status, or null if unknown
     */
    public AccountStatus getAccountStatus(long id) {
        AccountStatus cached = statusCache.get(id);
        if (cached == null || cached == AccountStatus.UNVERIFIED || cached == AccountStatus.EXPIRED) {
            maybeSyncCachedStatusFromStorage(id);
            cached = statusCache.get(id);
        }
        return cached;
    }

    /**
     * Update the in-memory status cache entry.
     */
    public void cacheStatus(long id, AccountStatus status) {
        statusCache.put(id, status);
        statusStorageSyncAt.put(id, System.currentTimeMillis());
    }

    private void maybeSyncCachedStatusFromStorage(long id) {
        long now = System.currentTimeMillis();
        Long lastSyncAt = statusStorageSyncAt.get(id);
        if (lastSyncAt != null && now - lastSyncAt < STATUS_STORAGE_SYNC_INTERVAL_MS) {
            return;
        }

        statusStorageSyncAt.put(id, now);
        try {
            ClientAccount account = accountDAO.findById(id);
            if (account == null) {
                statusCache.remove(id);
                statusStorageSyncAt.remove(id);
                return;
            }
            syncCachedStatusFromStorage(account);
        } catch (Exception e) {
            ClientPlatform.debug("Could not sync cached account status for " + id + ": " + e.getMessage());
        }
    }

    private void syncCachedStatusFromStorage(ClientAccount account) {
        if (account == null || account.getStatus() == null) {
            return;
        }

        long id = account.getId();
        AccountStatus stored = account.getStatus();
        statusCache.compute(id, (ignored, cached) -> {
            if (cached == null || cached == stored) {
                return stored;
            }

            // UNVERIFIED is a transient reachability state. Do not let a stale
            // row downgrade a healthier status produced inside this JVM.
            if (stored == AccountStatus.UNVERIFIED && isDurableStatus(cached)) {
                return cached;
            }

            ClientPlatform.debug(
                "Synced cached status for account " + id
                    + " ("
                    + account.getProfileName()
                    + ") from "
                    + cached
                    + " to "
                    + stored);
            return stored;
        });
        statusStorageSyncAt.put(id, System.currentTimeMillis());
    }

    private static boolean isDurableStatus(AccountStatus status) {
        return status == AccountStatus.VALID || status == AccountStatus.REFRESHED
            || status == AccountStatus.UNAUTHED
            || status == AccountStatus.EXPIRED;
    }

    // =========================================================================
    // Background refresh internals
    // =========================================================================

    private void validateAllAccounts() {
        try {
            List<ClientAccount> accounts = accountDAO.listAll();
            // Seed status cache before validation so render code has data immediately
            for (ClientAccount account : accounts) {
                statusCache.putIfAbsent(account.getId(), account.getStatus());
            }
            ClientPlatform.debug("Validating " + accounts.size() + " accounts on startup");
            for (ClientAccount account : accounts) {
                try {
                    validateOrRefresh(account.getId(), null);
                } catch (Exception e) {
                    WawelCore.LOG.warn(
                        "Error validating account {} ({}): {}",
                        account.getId(),
                        account.getProfileName(),
                        e.getMessage());
                }
            }
        } catch (Exception e) {
            WawelCore.LOG.warn("Error during startup account validation: {}", e.getMessage());
        }
    }

    private void periodicCheck() {
        try {
            List<ClientAccount> accounts = accountDAO.listAll();
            long now = System.currentTimeMillis();

            for (ClientAccount account : accounts) {
                try {
                    AccountStatus status = account.getStatus();
                    syncCachedStatusFromStorage(account);

                    if (status == AccountStatus.EXPIRED) {
                        // Needs user intervention, skip
                        continue;
                    }

                    if (status == AccountStatus.UNAUTHED) {
                        continue;
                    }

                    if (status == AccountStatus.UNVERIFIED) {
                        // Keep retrying UNVERIFIED accounts on a short cadence so they
                        // recover quickly when internet comes back after startup.
                        long delay = UNVERIFIED_RETRY_INTERVAL_MS;
                        long elapsed = now - account.getLastRefreshAttemptAt();
                        if (elapsed >= delay) {
                            validateOrRefresh(account.getId(), null);
                        }
                        continue;
                    }

                    // VALID or REFRESHED: check if stale
                    if ((now - account.getLastValidatedAt()) > STALE_THRESHOLD_MS) {
                        validateOrRefresh(account.getId(), null);
                    }
                } catch (Exception e) {
                    ClientPlatform
                        .debug("Error in periodic check for account " + account.getId() + ": " + e.getMessage());
                }
            }
        } catch (Exception e) {
            WawelCore.LOG.warn("Error during periodic account check: {}", e.getMessage());
        }
    }

    // =========================================================================
    // Token lifecycle
    // =========================================================================

    <V> CompletableFuture<V> schedule(java.util.concurrent.Callable<V> task) {
        CompletableFuture<V> future = new CompletableFuture<>();
        scheduler.execute(() -> {
            try {
                future.complete(task.call());
            } catch (Exception e) {
                future.completeExceptionally(e);
            }
        });
        return future;
    }

    CompletableFuture<LoginStep> beginPassword(String name, String username, String password) {
        return beginPassword(name, username, password, null);
    }

    CompletableFuture<LoginStep> beginPassword(String name, String username, String password, ClientProvider expected) {
        return schedule(() -> {
            ClientProvider provider = requireProvider(name);
            if (expected != null && (!expected.getName()
                .equals(name)
                || !TrustedProvider.from(expected)
                    .sameEndpoints(TrustedProvider.from(provider))))
                throw new IOException("Provider changed. Start again.");
            if (!loginMethods(name).contains(LoginMethod.PASSWORD))
                throw new IOException("Password sign-in unavailable.");
            String client = UuidUtil.toUnsigned(java.util.UUID.randomUUID());
            JsonObject response = yggdrasil.begin(provider, username, password, client, true);
            if (response == null || !response.has("wawelFactor") && !response.has("challenge"))
                return verified(provider, username, response);
            String ticket = FactorClient.ticket(provider, response);
            String origin = FactorClient.issuer(provider);
            String prompt = ClientPlatform.tr("wawelauth.gui.factor.prompt", username) + "\n" + origin;
            return LoginStep.prompt(prompt, (value, progress) -> schedule(() -> {
                checkProvider(provider);
                JsonObject answer = new JsonObject();
                answer.addProperty("challenge", ticket);
                answer.addProperty("clientToken", client);
                answer.addProperty("code", value.trim());
                JsonObject result = FactorClient.post(httpClient, provider, origin, "complete", answer);
                if (result == null || !result.has("clientToken")
                    || !client.equals(
                        result.get("clientToken")
                            .getAsString()))
                    throw new IOException("Verification response does not match this sign-in.");
                return verified(provider, username, result);
            }), () -> schedule(() -> {
                JsonObject cancel = new JsonObject();
                cancel.addProperty("challenge", ticket);
                cancel.addProperty("clientToken", client);
                return FactorClient.post(httpClient, provider, origin, "cancel", cancel);
            }));
        });
    }

    private void checkProvider(ClientProvider provider) throws IOException {
        ClientProvider current = requireProvider(provider.getName());
        if (!provider.authUrl("")
            .equals(current.authUrl("")) || !java.util.Objects.equals(provider.getApiRoot(), current.getApiRoot())
            || !java.util.Objects.equals(provider.getSessionServerUrl(), current.getSessionServerUrl())
            || !loginMethods(provider.getName()).contains(LoginMethod.PASSWORD))
            throw new IOException("Provider changed. Start again.");
    }

    LoginStep verifiedDevice(ClientProvider provider,
        industries.angelic.wawelauth.wawelclient.oauth.DeviceAuthorization.LoginResult result) {
        return LoginStep.ready(() -> schedule(() -> {
            checkProvider(provider);
            ClientAccount account = new ClientAccount();
            account.setProviderName(provider.getName());
            OAuthSession.Device.apply(account, result);
            return saveLogin(account, LoginMethod.OAUTH).getId();
        }));
    }

    private LoginStep verified(ClientProvider provider, String username, JsonObject response) throws Exception {
        ClientAccount account = yggdrasil.finish(provider, username, response);
        return LoginStep.ready(() -> schedule(() -> {
            checkProvider(provider);
            return saveLogin(account, LoginMethod.PASSWORD).getId();
        }));
    }

    public FactorClient factors(ClientAccount account) {
        return new FactorClient(this, requireProvider(account.getProviderName()), account, httpClient);
    }

    ClientAccount factorAccount(ClientProvider provider, long id, String user, boolean initial) throws Exception {
        checkProvider(provider);
        if (FactorClient.issuer(provider) == null || AccountActionPolicy.beforeProbe(provider) != AccountActions.PENDING
            || initial && !discoverAccountActions(provider).canManageFactors())
            throw new IOException("Two-step verification unavailable.");
        ClientAccount current = accountDAO.findById(id);
        if (current == null || !provider.getName()
            .equals(current.getProviderName()) || !user.equals(current.getUserUuid()))
            throw new IOException("Account changed.");
        return initial ? requireVerifiedAccount(id, provider) : current;
    }

    void expireFactorSession(long id, String session) {
        withTokenLock(id, () -> {
            ClientAccount account = accountDAO.findById(id);
            if (account != null && session.equals(account.getAccessToken())) {
                account.setAccessToken("");
                AccountSession.failed(account, AccountStatus.EXPIRED, "Sign in again.");
                updateAccount(account);
            }
        });
    }

    private static void credentialProof(ClientProvider provider, AccountActions actions, String code, JsonObject body) {
        if (code == null || code.trim()
            .isEmpty()) return;
        if (!actions.canManageFactors() || !resolveServicesBase(provider).equals(FactorClient.issuer(provider)))
            throw new IllegalArgumentException("Verification requires the configured HTTPS provider.");
        body.addProperty("code", code.trim());
    }

    private ClientProvider requireProvider(String name) {
        ClientProvider provider = providerDAO.findByName(name);
        if (provider == null) throw new IllegalArgumentException("Unknown provider: " + name);
        return provider;
    }

    /** Supported sign-in choices. Discovery here is local and does not open a browser or contact the provider. */
    public EnumSet<LoginMethod> loginMethods(String name) {
        if (StringUtil.trimToNull(name) == null) return EnumSet.noneOf(LoginMethod.class);
        if (BuiltinProviders.isOfflineProvider(name)) return EnumSet.of(LoginMethod.OFFLINE);
        if (BuiltinProviders.isMojangProvider(name)) return EnumSet.of(LoginMethod.MICROSOFT);
        if (providerOAuth.apply(name) != null) return EnumSet.of(LoginMethod.PASSWORD, LoginMethod.OAUTH);
        return EnumSet.of(LoginMethod.PASSWORD);
    }

    private OAuthSession interactiveSession(LoginMethod method, ClientProvider provider) {
        String name = provider.getName();
        if (!loginMethods(name).contains(method)) return null;
        if (method == LoginMethod.MICROSOFT) return microsoft;
        if (method != LoginMethod.OAUTH) return null;
        DeviceOAuthClient device = providerOAuth.apply(name);
        return device == null ? null : new OAuthSession.Device(device, yggdrasil);
    }

    private ClientAccount saveLogin(ClientAccount account, LoginMethod method) {
        long now = System.currentTimeMillis();
        account.setCreatedAt(now);
        account.setLastValidatedAt(now);
        account.setTokenIssuedAt(now);
        if (method != LoginMethod.OFFLINE) account.setStatus(AccountStatus.VALID);
        if (method == LoginMethod.MICROSOFT || method == LoginMethod.OAUTH) account.setLastRefreshAttemptAt(now);

        String provider = account.getProviderName();
        ClientAccount existing = account.getProfileUuid() == null ? null
            : accountDAO.findByProviderAndProfile(provider, account.getProfileUuid());
        // Only a password login can promote an unbound user. Never overwrite a different bound profile.
        if (existing == null && method == LoginMethod.PASSWORD) {
            existing = accountDAO.findUnboundByProviderAndUser(provider, account.getUserUuid());
        }
        if (existing == null) {
            account.setId(accountDAO.create(account));
            statusCache.put(account.getId(), account.getStatus());
        } else {
            account.setId(existing.getId());
            account.setCreatedAt(existing.getCreatedAt());
            if (method == LoginMethod.OFFLINE) {
                account.setLocalSkinPath(existing.getLocalSkinPath());
                account.setLocalSkinModel(existing.getLocalSkinModel());
                account.setLocalCapePath(existing.getLocalCapePath());
            }
            withTokenLock(account.getId(), () -> updateAccount(account));
        }
        WawelCore.LOG.info("Signed in '{}' on provider '{}' via {}", account.getProfileName(), provider, method);
        return account;
    }

    private void updateAccount(ClientAccount account) {
        accountDAO.update(account);
        statusCache.put(account.getId(), account.getStatus());
    }

    private void doRegister(String providerName, String username, String password, String inviteToken)
        throws IOException, YggdrasilRequestException {
        ClientProvider provider = requireProvider(providerName);
        String cleanUsername = username == null ? null : username.trim();
        if (cleanUsername == null || cleanUsername.isEmpty()) {
            throw new IllegalArgumentException("Username is required.");
        }
        if (password == null || password.isEmpty()) {
            throw new IllegalArgumentException("Password is required.");
        }

        AccountActions actions = discoverAccountActions(provider);
        if (!actions.canRegister()) {
            throw new IllegalArgumentException("Registration is unavailable for this provider.");
        }
        if (actions.requiresInvite() && StringUtil.trimToNull(inviteToken) == null) {
            throw new IllegalArgumentException("Invite token is required.");
        }

        JsonObject body = new JsonObject();
        body.addProperty("username", cleanUsername);
        body.addProperty("password", password);
        if (inviteToken != null && !inviteToken.trim()
            .isEmpty()) {
            body.addProperty("inviteToken", inviteToken.trim());
        }

        String baseUrl = resolveServicesBase(provider);
        String registerUrl = baseUrl + "/api/wawelauth/register";
        httpClient.postJson(provider, registerUrl, body);
        WawelCore.LOG.info("Registered account '{}' on provider '{}'", cleanUsername, providerName);
    }

    private void doChangePassword(ClientAccount account, String currentPassword, String newPassword, String code)
        throws IOException, YggdrasilRequestException {
        if (account == null) {
            throw new IllegalArgumentException("Account is required.");
        }

        String current = StringUtil.trimToNull(currentPassword);
        String next = StringUtil.trimToNull(newPassword);
        if (current == null) {
            throw new IllegalArgumentException("Current password is required.");
        }
        if (next == null) {
            throw new IllegalArgumentException("New password is required.");
        }
        if (current.equals(next)) {
            throw new IllegalArgumentException("New password must differ from current password.");
        }

        ClientProvider provider = providerDAO.findByName(account.getProviderName());
        AccountActions actions = discoverAccountActions(provider);
        if (!actions.canChangePassword()) {
            throw new IllegalArgumentException("Password changes are unavailable for this provider.");
        }

        account = requireVerifiedAccount(account.getId(), provider);

        JsonObject body = new JsonObject();
        body.addProperty("accessToken", account.getAccessToken());
        if (account.getClientToken() != null && !account.getClientToken()
            .trim()
            .isEmpty()) {
            body.addProperty("clientToken", account.getClientToken());
        }
        body.addProperty("currentPassword", current);
        credentialProof(provider, actions, code, body);
        body.addProperty("newPassword", next);

        String baseUrl = resolveServicesBase(provider);
        httpClient.postJson(provider, baseUrl + "/api/wawelauth/change-password", body);
        WawelCore.LOG.info(
            "Changed password for account '{}' on provider '{}'",
            account.getProfileName(),
            account.getProviderName());
    }

    private void doDeleteWawelAuthAccount(ClientAccount account, String currentPassword, String code)
        throws IOException, YggdrasilRequestException {
        if (account == null) {
            throw new IllegalArgumentException("Account is required.");
        }

        String current = StringUtil.trimToNull(currentPassword);
        if (current == null) {
            throw new IllegalArgumentException("Current password is required.");
        }

        ClientProvider provider = providerDAO.findByName(account.getProviderName());
        AccountActions actions = discoverAccountActions(provider);
        if (!actions.canDeleteAccount()) {
            throw new IllegalArgumentException("Account deletion is unavailable for this provider.");
        }

        account = requireVerifiedAccount(account.getId(), provider);

        JsonObject body = new JsonObject();
        body.addProperty("accessToken", account.getAccessToken());
        if (account.getClientToken() != null && !account.getClientToken()
            .trim()
            .isEmpty()) {
            body.addProperty("clientToken", account.getClientToken());
        }
        body.addProperty("currentPassword", current);
        credentialProof(provider, actions, code, body);

        String baseUrl = resolveServicesBase(provider);
        httpClient.postJson(provider, baseUrl + "/api/wawelauth/delete-account", body);

        String targetProvider = account.getProviderName();
        String targetUserUuid = StringUtil.trimToNull(account.getUserUuid());
        List<ClientAccount> providerAccounts = accountDAO.findByProvider(targetProvider);
        int removed = 0;
        for (ClientAccount candidate : providerAccounts) {
            if (shouldRemoveLocalAccountAfterServerDelete(candidate, account, targetUserUuid)) {
                accountDAO.delete(candidate.getId());
                statusCache.remove(candidate.getId());
                statusStorageSyncAt.remove(candidate.getId());
                removed++;
            }
        }

        if (removed == 0) {
            accountDAO.delete(account.getId());
            statusCache.remove(account.getId());
            statusStorageSyncAt.remove(account.getId());
        }

        WawelCore.LOG.info(
            "Deleted server account '{}' on provider '{}'; removed {} local account row(s)",
            account.getProfileName(),
            account.getProviderName(),
            removed > 0 ? removed : 1);
    }

    private AccountActions discoverAccountActions(ClientProvider provider)
        throws IOException, YggdrasilRequestException {
        AccountActions restriction = AccountActionPolicy.beforeProbe(provider);
        if (restriction != AccountActions.PENDING) return restriction;
        JsonObject metadata = httpClient.getJson(provider, resolveMetadataBase(provider));
        return AccountActionPolicy.fromMetadata(provider, metadata);
    }

    private ReentrantLock accountTokenLock(long accountId) {
        return accountTokenLocks.computeIfAbsent(accountId, k -> new ReentrantLock());
    }

    /**
     * Runs {@code action} holding the account's token lock, so it can't interleave with a validate or refresh that
     * would write an older token back.
     */
    void withTokenLock(long accountId, Runnable action) {
        ReentrantLock lock = accountTokenLock(accountId);
        lock.lock();
        try {
            action.run();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Read and write the same full row while holding the account lock. A queued refresh may predate
     * a new interactive login, including changes to the user, profile properties and login method.
     */
    private ClientAccount validateOrRefresh(long id, ClientProvider selectedProvider) {
        ReentrantLock lock = accountTokenLock(id);
        lock.lock();
        try {
            ClientAccount current = accountDAO.findById(id);
            if (current == null) throw new IllegalArgumentException("Account not found: " + id);
            if (selectedProvider != null && !selectedProvider.getName()
                .equals(current.getProviderName())) {
                throw new IllegalArgumentException("The account's provider has changed.");
            }
            ClientProvider provider = selectedProvider != null ? selectedProvider
                : providerDAO.findByName(current.getProviderName());
            // A profile reference is never a provider credential. Its active state belongs to this process.
            if (current.launcherOnly()) {
                current.setStatus(statusCache.getOrDefault(id, AccountStatus.UNVERIFIED));
                return current;
            }
            validateLocked(current, provider);
            updateAccount(current);
            return current;
        } finally {
            lock.unlock();
        }
    }

    private ClientAccount requireVerifiedAccount(long id, ClientProvider provider) throws IOException {
        ClientAccount current = validateOrRefresh(id, provider);
        if (current.launcherOnly()) {
            throw new IllegalArgumentException("Sign in through Manage Accounts to use provider tools.");
        }
        if (current.getStatus() == AccountStatus.EXPIRED) {
            throw new IllegalArgumentException("Account token expired. Please re-authenticate first.");
        }
        if (current.getStatus() == AccountStatus.UNVERIFIED) {
            throw new IOException("Account token could not be verified (provider unreachable).");
        }
        return current;
    }

    private void validateLocked(ClientAccount account, ClientProvider provider) {
        if (provider == null) {
            AccountSession.failed(account, AccountStatus.EXPIRED, "Provider not found");
            return;
        }
        // Resolve after reloading. Reauthentication may have changed the method on this same account.
        LoginMethod method = LoginMethod.forAccount(
            loginMethods(account.getProviderName()),
            StringUtil.trimToNull(account.getRefreshToken()) != null);
        if (method == LoginMethod.OFFLINE) {
            OfflineAccount.markUnauthed(account);
        } else if (method == LoginMethod.PASSWORD) {
            yggdrasil.validateOrRefresh(provider, account);
        } else {
            ClientProvider effective = applyRuntimeProviderOverrides(provider);
            OAuthSession session = interactiveSession(method, effective);
            if (session == null) {
                AccountSession.failed(account, AccountStatus.EXPIRED, "OAuth provider handler not found");
                return;
            }
            session.validateOrRefresh(effective, account);
        }
    }

    void setProviderRegistry(ProviderRegistry registry) {
        this.registry = registry;
    }

    private ClientProvider applyRuntimeProviderOverrides(ClientProvider provider) {
        return registry == null ? provider : registry.applyRuntimeOverrides(provider);
    }

    private String doUploadTexturesMicrosoft(ClientAccount account, ClientProvider provider, File skinFile,
        File capeFile, boolean skinSlim) throws IOException, YggdrasilRequestException {
        if (skinFile == null && capeFile != null) {
            throw new IllegalArgumentException("Microsoft accounts do not support custom cape upload.");
        }
        if (skinFile == null) {
            throw new IllegalArgumentException("Select a skin file. Microsoft cape upload is not supported.");
        }

        ensureReadablePngFile(skinFile, "Skin");

        // Mojang/Microsoft accounts use Minecraft Services tokens; validate against profile endpoint.
        account = requireVerifiedAccount(account.getId(), provider);

        String accessToken = account.getAccessToken();
        String baseUrl = resolveServicesBase(provider);
        String skinUrl = baseUrl + "/minecraft/profile/skins";

        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("variant", skinSlim ? "slim" : "classic");
        httpClient.postMultipart(provider, skinUrl, accessToken, "file", skinFile, "image/png", fields);

        String result = capeFile != null ? "Uploaded skin. Microsoft API does not support custom cape upload."
            : "Uploaded skin.";
        ClientPlatform.debug("Texture upload completed for Microsoft account " + account.getId() + ": " + result);
        return result;
    }

    private String doDeleteTextures(ClientAccount account) throws IOException, YggdrasilRequestException {
        if (account.getProfileUuid() == null) {
            throw new IllegalArgumentException("Selected account has no bound profile UUID.");
        }

        ClientProvider provider = providerDAO.findByName(account.getProviderName());
        if (provider == null) {
            throw new IllegalArgumentException("Provider not found: " + account.getProviderName());
        }
        TextureUploadSupport resets = AccountActionPolicy.resets(provider, fetchUploadSupport(account, provider));
        if (!resets.skin() || (!BuiltinProviders.isMojangProvider(provider.getName()) && !resets.cape())) {
            throw new IllegalArgumentException("Resetting all textures is unavailable for this account.");
        }
        if (BuiltinProviders.isOfflineProvider(provider.getName())) {
            return doDeleteOfflineTextures(account);
        }
        if (BuiltinProviders.isMojangProvider(provider.getName())) {
            return doDeleteTexturesMicrosoft(account, provider);
        }

        // Ensure the account token is usable before delete.
        account = requireVerifiedAccount(account.getId(), provider);

        String accessToken = account.getAccessToken();
        String baseUrl = resolveServicesBase(provider);
        String profileId = UuidUtil.toUnsigned(account.getProfileUuid());

        httpClient.deleteWithAuth(provider, baseUrl + "/api/user/profile/" + profileId + "/skin", accessToken);
        httpClient.deleteWithAuth(provider, baseUrl + "/api/user/profile/" + profileId + "/cape", accessToken);

        String result = "Skin and cape reset.";
        ClientPlatform.debug("Texture delete completed for account " + account.getId() + ": " + result);
        return result;
    }

    private String doDeleteTexture(ClientAccount account, TextureType textureType)
        throws IOException, YggdrasilRequestException {
        if (textureType == null) {
            throw new IllegalArgumentException("Texture type is required.");
        }
        if (textureType != TextureType.SKIN && textureType != TextureType.CAPE) {
            throw new IllegalArgumentException("Only skin and cape reset are supported.");
        }
        if (account.getProfileUuid() == null) {
            throw new IllegalArgumentException("Selected account has no bound profile UUID.");
        }

        ClientProvider provider = providerDAO.findByName(account.getProviderName());
        if (provider == null) {
            throw new IllegalArgumentException("Provider not found: " + account.getProviderName());
        }
        TextureUploadSupport resets = AccountActionPolicy.resets(provider, fetchUploadSupport(account, provider));
        if (textureType == TextureType.SKIN ? !resets.skin() : !resets.cape()) {
            throw new IllegalArgumentException("Resetting this texture is unavailable for this account.");
        }
        if (BuiltinProviders.isOfflineProvider(provider.getName())) {
            return doDeleteOfflineTexture(account, textureType);
        }
        if (BuiltinProviders.isMojangProvider(provider.getName())) {
            return doDeleteTexturesMicrosoft(account, provider);
        }

        account = requireVerifiedAccount(account.getId(), provider);

        String accessToken = account.getAccessToken();
        String baseUrl = resolveServicesBase(provider);
        String profileId = UuidUtil.toUnsigned(account.getProfileUuid());
        httpClient.deleteWithAuth(
            provider,
            baseUrl + "/api/user/profile/" + profileId + "/" + textureType.getApiName(),
            accessToken);

        String result = textureType == TextureType.SKIN ? "Skin reset." : "Cape removed.";
        ClientPlatform.debug("Texture delete completed for account " + account.getId() + ": " + result);
        return result;
    }

    private String doDeleteTexturesMicrosoft(ClientAccount account, ClientProvider provider)
        throws IOException, YggdrasilRequestException {
        // Validate/refresh Microsoft token.
        account = requireVerifiedAccount(account.getId(), provider);

        String accessToken = account.getAccessToken();
        String baseUrl = resolveServicesBase(provider);
        httpClient.deleteWithAuth(provider, baseUrl + "/minecraft/profile/skins/active", accessToken);

        String result = "Skin reset.";
        ClientPlatform.debug("Texture delete completed for Microsoft account " + account.getId() + ": " + result);
        return result;
    }

    private String doDeleteOfflineTextures(ClientAccount account) {
        account.setLocalSkinPath(null);
        account.setLocalSkinModel(null);
        account.setLocalCapePath(null);
        accountDAO.update(account);
        return "Cleared local offline skin and cape.";
    }

    private String doDeleteOfflineTexture(ClientAccount account, TextureType textureType) {
        if (textureType == TextureType.SKIN) {
            account.setLocalSkinPath(null);
            account.setLocalSkinModel(null);
            accountDAO.update(account);
            return "Cleared local offline skin.";
        }
        if (textureType == TextureType.CAPE) {
            account.setLocalCapePath(null);
            accountDAO.update(account);
            return "Cleared local offline cape.";
        }
        throw new IllegalArgumentException("Only skin and cape reset are supported.");
    }

    private static String resolveServicesBase(ClientProvider provider) {
        String base = provider.getServicesUrl();
        if (base == null || base.trim()
            .isEmpty()) {
            base = provider.getApiRoot();
        }
        if (base == null || base.trim()
            .isEmpty()) {
            throw new IllegalArgumentException("Provider has no services/api base URL.");
        }
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }

    private static String resolveMetadataBase(ClientProvider provider) {
        String base = provider.getApiRoot();
        if (base == null || base.trim()
            .isEmpty()) {
            base = resolveServicesBase(provider);
        }
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }

    private static boolean shouldRemoveLocalAccountAfterServerDelete(ClientAccount candidate, ClientAccount anchor,
        String anchorUserUuid) {
        if (candidate == null || anchor == null) {
            return false;
        }

        if (anchorUserUuid != null) {
            String candidateUserUuid = StringUtil.trimToNull(candidate.getUserUuid());
            return anchorUserUuid.equalsIgnoreCase(candidateUserUuid);
        }

        if (anchor.getProfileUuid() != null && candidate.getProfileUuid() != null) {
            return anchor.getProfileUuid()
                .equals(candidate.getProfileUuid());
        }

        return candidate.getId() == anchor.getId();
    }

    private static void ensureReadablePngFile(File file, String label) {
        ensureReadableImageFile(file, label);
        String lower = file.getName()
            .toLowerCase();
        if (!lower.endsWith(".png")) {
            throw new IllegalArgumentException(label + " file must be a .png image.");
        }
    }

    private static void ensureReadableImageFile(File file, String label) {
        if (file == null) return;
        if (!file.isFile()) {
            throw new IllegalArgumentException(label + " file does not exist: " + file.getAbsolutePath());
        }
        if (!file.canRead()) {
            throw new IllegalArgumentException(label + " file is not readable: " + file.getAbsolutePath());
        }
        String lower = file.getName()
            .toLowerCase();
        if (!lower.endsWith(".png") && !lower.endsWith(".gif")) {
            throw new IllegalArgumentException(label + " file must be a .png or .gif image.");
        }
    }

    private static String imageContentTypeFor(File file) {
        String lower = file.getName()
            .toLowerCase();
        return lower.endsWith(".gif") ? "image/gif" : "image/png";
    }

    // =========================================================================
    // Status update helpers
    // =========================================================================

    private String doUploadTextures(ClientAccount account, File skinFile, File capeFile, boolean skinSlim)
        throws IOException, YggdrasilRequestException {
        if (account.getProfileUuid() == null) {
            throw new IllegalArgumentException("Selected account has no bound profile UUID.");
        }

        ClientProvider provider = providerDAO.findByName(account.getProviderName());
        if (provider == null) {
            throw new IllegalArgumentException("Provider not found: " + account.getProviderName());
        }
        TextureUploadSupport uploads = AccountActionPolicy.uploads(provider, fetchUploadSupport(account, provider));
        if (skinFile != null && !uploads.skin()) {
            throw new IllegalArgumentException("Skin upload is unavailable for this account.");
        }
        if (capeFile != null && !uploads.cape() && !BuiltinProviders.isMojangProvider(provider.getName())) {
            throw new IllegalArgumentException("Cape upload is unavailable for this account.");
        }
        if (BuiltinProviders.isOfflineProvider(provider.getName())) {
            return doUploadOfflineTextures(account, skinFile, capeFile, skinSlim);
        }
        if (BuiltinProviders.isMojangProvider(provider.getName())) {
            return doUploadTexturesMicrosoft(account, provider, skinFile, capeFile, skinSlim);
        }

        // Ensure the account token is usable before upload.
        account = requireVerifiedAccount(account.getId(), provider);

        if (skinFile == null && capeFile == null) {
            throw new IllegalArgumentException("Select a skin or cape file.");
        }
        if (skinFile != null) {
            ensureReadableImageFile(skinFile, "Skin");
        }
        if (capeFile != null) {
            ensureReadableImageFile(capeFile, "Cape");
        }

        String accessToken = account.getAccessToken();
        String baseUrl = resolveServicesBase(provider);
        String profileId = UuidUtil.toUnsigned(account.getProfileUuid());

        int uploaded = 0;

        if (skinFile != null) {
            String skinUrl = baseUrl + "/api/user/profile/" + profileId + "/skin";
            Map<String, String> skinFields = new LinkedHashMap<>();
            skinFields.put("model", skinSlim ? "slim" : "");
            httpClient.putMultipart(
                provider,
                skinUrl,
                accessToken,
                "file",
                skinFile,
                imageContentTypeFor(skinFile),
                skinFields);
            uploaded++;
        }

        if (capeFile != null) {
            String capeUrl = baseUrl + "/api/user/profile/" + profileId + "/cape";
            Map<String, String> capeFields = new LinkedHashMap<>();
            httpClient.putMultipart(
                provider,
                capeUrl,
                accessToken,
                "file",
                capeFile,
                imageContentTypeFor(capeFile),
                capeFields);
            uploaded++;
        }

        String result;
        if (uploaded == 2) {
            result = "Uploaded skin and cape.";
        } else if (skinFile != null) {
            result = "Uploaded skin.";
        } else {
            result = "Uploaded cape.";
        }
        ClientPlatform.debug("Texture upload completed for account " + account.getId() + ": " + result);
        return result;
    }

    private String doUploadTexture(ClientAccount account, TextureType textureType, File file, boolean skinSlim)
        throws IOException, YggdrasilRequestException {
        if (textureType == null) {
            throw new IllegalArgumentException("Texture type is required.");
        }
        if (textureType == TextureType.SKIN) {
            return doUploadTextures(account, file, null, skinSlim);
        }
        if (textureType == TextureType.CAPE) {
            return doUploadTextures(account, null, file, false);
        }
        throw new IllegalArgumentException("Only skin and cape upload are supported.");
    }

    private String doUploadOfflineTextures(ClientAccount account, File skinFile, File capeFile, boolean skinSlim)
        throws IOException {
        if (skinFile == null && capeFile == null) {
            throw new IllegalArgumentException("Select a skin or cape file.");
        }

        if (skinFile != null) {
            ensureReadablePngFile(skinFile, "Skin");
            account.setLocalSkinPath(skinFile.getAbsolutePath());
            account.setLocalSkinModel(skinSlim ? SkinModel.SLIM : SkinModel.CLASSIC);
        }
        if (capeFile != null) {
            ensureReadableImageFile(capeFile, "Cape");
            account.setLocalCapePath(capeFile.getAbsolutePath());
        }
        accountDAO.update(account);
        if (skinFile != null && capeFile != null) {
            return "Applied skin and cape.";
        }
        if (skinFile != null) {
            return "Applied skin.";
        }
        return "Applied cape.";
    }

}
