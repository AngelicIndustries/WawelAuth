package industries.angelic.wawelauth.wawelclient;

import java.io.IOException;
import java.net.URI;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.util.Session;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.exceptions.AuthenticationException;
import com.mojang.authlib.exceptions.AuthenticationUnavailableException;
import com.mojang.authlib.exceptions.InvalidCredentialsException;
import com.mojang.authlib.properties.Property;

import industries.angelic.angellib.util.StringUtil;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.mixins.early.minecraft.AccessorMinecraft;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilHttpClient;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilRequestException;
import industries.angelic.wawelauth.wawelclient.storage.ClientAccountDAO;
import industries.angelic.wawelauth.wawelclient.storage.ClientProviderDAO;
import industries.angelic.wawelauth.wawelcore.data.UuidUtil;
import industries.angelic.wawelauth.wawelcore.ping.WawelPingPayload;
import industries.angelic.wawelauth.wawelcore.util.Base64Decoding;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;

/**
 * Bridge between WawelAuth account system and vanilla auth/session.
 * Session swap, joinServer redirect, texture verification, domain whitelisting,
 * and profile fetching from custom providers.
 */
public class SessionBridge {

    private static final String MOJANG_PROVIDER_NAME = BuiltinProviders.MOJANG_PROVIDER_NAME;
    private static final String[] VANILLA_SKIN_DOMAINS = { ".minecraft.net", ".mojang.com" };
    private final YggdrasilHttpClient httpClient;
    private final ClientProviderDAO providerDAO;
    private final ClientAccountDAO accountDAO;
    private final AccountManager accountManager;
    private final ExecutorService profileFetchExecutor;

    /** Session that was active when the bridge was constructed. */
    private final Session originalSession;

    private volatile ClientAccount activeAccount;
    private volatile ClientProvider activeProvider;
    private volatile String lastActivationError;
    private volatile long defaultAccountId = -1L;
    /** The automatic account per server, for the server list, which asks every frame. */
    private final Map<ServerCapabilities, AutomaticChoice> automaticChoices = Collections
        .synchronizedMap(new WeakHashMap<>());
    private volatile AutomaticChoice automaticChoiceWithoutCapabilities;
    private static final long AUTOMATIC_CHOICE_TTL_NANOS = 5_000_000_000L;
    /** The providers per server entry, for player faces in the server list, which ask every frame. */
    private final Map<ServerData, ServerTrust> serverTrust = Collections.synchronizedMap(new WeakHashMap<>());
    private volatile List<ClientProvider> trustedProviders = Collections.emptyList();
    private volatile List<PublicKey> trustedKeys = Collections.emptyList();
    private final ConcurrentHashMap<String, GameProfile> profileCache = new ConcurrentHashMap<>();
    /**
     * Offline accounts' local skins by profile, as last read from the account database. Drawing asks for them every
     * frame; they are read again after any account write here, and every few seconds, since another game sharing the
     * database may change them.
     */
    private final ConcurrentHashMap<UUID, Optional<OfflineLocalSkin>> offlineSkins = new ConcurrentHashMap<>();
    private volatile long offlineSkinsWrites = Long.MIN_VALUE;
    private volatile long offlineSkinsReadAt;
    private static final long OFFLINE_SKINS_TTL_NANOS = 5_000_000_000L;
    private final ConcurrentHashMap<String, Boolean> profileFetchInFlight = new ConcurrentHashMap<>();
    private final ThreadLocal<ClientProvider> activeProviderContext = new ThreadLocal<>();

    public SessionBridge(YggdrasilHttpClient httpClient, ClientProviderDAO providerDAO, ClientAccountDAO accountDAO,
        AccountManager accountManager) {
        this(
            httpClient,
            providerDAO,
            accountDAO,
            accountManager,
            Minecraft.getMinecraft()
                .getSession());
    }

    SessionBridge(YggdrasilHttpClient httpClient, ClientProviderDAO providerDAO, ClientAccountDAO accountDAO,
        AccountManager accountManager, Session originalSession) {
        this.httpClient = httpClient;
        this.providerDAO = providerDAO;
        this.accountDAO = accountDAO;
        this.accountManager = accountManager;
        this.originalSession = originalSession;
        this.profileFetchExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "WawelAuth-ProfileFetch");
            t.setDaemon(true);
            return t;
        });
    }

    public void setActiveProviderContext(ClientProvider provider) {
        if (provider == null) {
            activeProviderContext.remove();
        } else {
            activeProviderContext.set(provider);
        }
    }

    public void clearActiveProviderContext() {
        activeProviderContext.remove();
    }

    public ClientProvider getActiveProviderContext() {
        return activeProviderContext.get();
    }

    // =========================================================================
    // Account activation / session swap
    // =========================================================================

    /** Swap the MC session to this account and build trusted provider list. */
    public void activateAccount(long accountId) {
        clearActiveAccount();

        ClientAccount account = accountDAO.findById(accountId);
        if (account == null) {
            WawelAuth.LOG.warn("Cannot activate account {}: not found", accountId);
            this.lastActivationError = "Account not found";
            return;
        }
        if (account.getStatus() == AccountStatus.EXPIRED) {
            WawelAuth.LOG.warn(
                "Cannot activate account {} ({}): token expired, re-authentication required",
                accountId,
                account.getProfileName());
            this.lastActivationError = "Account '" + account.getProfileName()
                + "' has expired, re-authentication required";
            return;
        }

        ClientProvider provider = providerDAO.findByName(account.getProviderName());
        if (provider == null) {
            WawelAuth.LOG
                .warn("Cannot activate account {}: provider '{}' not found", accountId, account.getProviderName());
            this.lastActivationError = "Provider '" + account.getProviderName() + "' not found";
            return;
        }

        if (account.getProfileUuid() == null || account.getProfileName() == null) {
            WawelAuth.LOG.warn("Cannot activate account {}: no profile bound", accountId);
            this.lastActivationError = "Account has no profile bound";
            return;
        }

        String token = accountManager.getUsableAccessToken(account);
        boolean offlineAccount = BuiltinProviders.isOfflineProvider(provider.getName());

        // Build new session
        Session newSession = new Session(
            account.getProfileName(),
            account.getProfileUuid()
                .toString(),
            token,
            offlineAccount ? "legacy" : "mojang");

        // Swap session
        ((AccessorMinecraft) Minecraft.getMinecraft()).wawelauth$setSession(newSession);

        this.activeAccount = account;
        this.activeProvider = provider;
        this.lastActivationError = null;

        // Provisional trust set until live capabilities arrive
        buildTrustedProviders(provider);

        WawelAuth
            .debug("Activated account '" + account.getProfileName() + "' on provider '" + provider.getName() + "'");
    }

    /** Clear the active account and restore the session that was active at startup. */
    public void clearActiveAccount() {
        this.activeAccount = null;
        this.activeProvider = null;
        this.lastActivationError = null;
        this.trustedProviders = Collections.emptyList();
        this.trustedKeys = Collections.emptyList();
        this.profileCache.clear();
        this.profileFetchInFlight.clear();
        activeProviderContext.remove();
        ((AccessorMinecraft) Minecraft.getMinecraft()).wawelauth$setSession(originalSession);
    }

    /** Clear cached profiles for this UUID so next fetch is fresh. */
    public void invalidateProfileCache(UUID profileId) {
        if (profileId == null) return;
        String fragment = "|" + UuidUtil.toUnsigned(profileId) + "|";
        profileCache.keySet()
            .removeIf(key -> key.contains(fragment));
    }

    /** Stop background threads. */
    public void shutdown() {
        profileFetchExecutor.shutdownNow();
    }

    public boolean hasActiveAccount() {
        return activeAccount != null && activeProvider != null;
    }

    /** Last activation error, or null. */
    public String getLastActivationError() {
        return lastActivationError;
    }

    public ClientProvider getActiveProvider() {
        return activeProvider;
    }

    public ClientAccount getActiveAccount() {
        return activeAccount;
    }

    /** Set trusted providers for the current connection. */
    public void setTrustedProviders(List<ClientProvider> providers) {
        if (providers == null || providers.isEmpty()) {
            this.trustedProviders = Collections.emptyList();
            this.trustedKeys = Collections.emptyList();
            return;
        }

        this.trustedProviders = new ArrayList<>(providers);
        this.trustedKeys = parsePublicKeys(this.trustedProviders);
    }

    /**
     * Build trusted providers from live server capabilities.
     * Vanilla/unadvertised: active + Mojang. WA servers: only explicitly matched providers.
     */
    public void applyServerCapabilities(ServerCapabilities capabilities) {
        ClientProvider active = this.activeProvider;
        setTrustedProviders(buildConnectionTrustedProviders(active, capabilities));
    }

    /**
     * The providers a connection to this server entry would trust, from its last ping: what joining it sets, with the
     * account the entry is bound to or the one {@link #peekAccountForUnboundServer} picks. Empty when joining keeps
     * the game's own session on a server without Wawel Auth, where the game finds skins itself.
     */
    public List<ClientProvider> trustedProvidersForServer(ServerData server) {
        if (!(server instanceof IServerDataExt ext)) return Collections.emptyList();
        ServerCapabilities capabilities = ext.getWawelCapabilities();
        long accountId = ext.getWawelAccountId();
        long writes = accountDAO.writes();
        long defaultId = this.defaultAccountId;
        long now = System.nanoTime();
        ServerTrust cached = serverTrust.get(server);
        if (cached != null && cached.capabilities == capabilities
            && cached.accountId == accountId
            && cached.writes == writes
            && cached.defaultId == defaultId
            && now - cached.readAtNanos < AUTOMATIC_CHOICE_TTL_NANOS) {
            return cached.providers;
        }

        ClientAccount account = null;
        if (accountId >= 0) {
            account = accountDAO.findById(accountId);
        } else {
            AutomaticAccount automatic = peekAccountForUnboundServer(capabilities);
            if (automatic != null) account = automatic.account;
        }
        ClientProvider provider = account == null ? null : providerDAO.findByName(account.getProviderName());

        boolean advertised = capabilities != null && capabilities.isWawelAuthAdvertised();
        List<ClientProvider> providers = provider == null && !advertised ? Collections.emptyList()
            : Collections.unmodifiableList(buildConnectionTrustedProviders(provider, capabilities));
        serverTrust.put(server, new ServerTrust(capabilities, accountId, writes, defaultId, now, providers));
        return providers;
    }

    /**
     * Find a single local account matching server capabilities.
     * Returns account id if exactly one matches, -1 otherwise.
     */
    public long findSingleMatchingAccountId(ServerCapabilities capabilities) {
        AcceptedAccounts accepted = AcceptedAccounts.of(capabilities);
        if (accepted == null) return -1L;

        long selectedId = -1L;
        int matches = 0;

        for (ClientAccount account : accountDAO.listAll()) {
            // EXPIRED needs user action
            if (account.getStatus() == AccountStatus.EXPIRED) {
                continue;
            }

            ClientProvider provider = providerDAO.findByName(account.getProviderName());
            if (provider == null || !accepted.accepts(provider)) {
                continue;
            }

            matches++;
            if (matches == 1) {
                selectedId = account.getId();
            } else {
                return -1L;
            }
        }

        return matches == 1 ? selectedId : -1L;
    }

    /**
     * Sets the account to join with on servers that have none bound, such as the one the game was started with.
     * -1 for none.
     */
    public void setDefaultAccountId(long accountId) {
        this.defaultAccountId = accountId;
    }

    /**
     * The account for a server with none bound: the default account when the server accepts it or doesn't say what
     * it accepts (a server without Wawel Auth), otherwise the only account the server accepts. -1 when there's none.
     */
    public long findAccountForUnboundServer(ServerCapabilities capabilities) {
        long defaultId = this.defaultAccountId;
        ClientAccount account = defaultId < 0 ? null : accountDAO.findById(defaultId);
        ClientProvider provider = account == null || account.getStatus() == AccountStatus.EXPIRED ? null
            : providerDAO.findByName(account.getProviderName());
        if (provider != null) {
            AcceptedAccounts accepted = AcceptedAccounts.of(capabilities);
            if (accepted == null || accepted.accepts(provider)) {
                return defaultId;
            }
        }
        return findSingleMatchingAccountId(capabilities);
    }

    /** Whether any saved account is one the server says it accepts. */
    public boolean hasAcceptedAccount(ServerCapabilities capabilities) {
        AcceptedAccounts accepted = AcceptedAccounts.of(capabilities);
        if (accepted == null) return false;
        for (ClientAccount account : accountDAO.listAll()) {
            ClientProvider provider = providerDAO.findByName(account.getProviderName());
            if (provider != null && accepted.accepts(provider)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The account {@link #findAccountForUnboundServer} would join this server with, for showing it beforehand, or
     * null. Read again after account changes and every few seconds, so it can be asked every frame.
     */
    public AutomaticAccount peekAccountForUnboundServer(ServerCapabilities capabilities) {
        long writes = accountDAO.writes();
        long defaultId = this.defaultAccountId;
        long now = System.nanoTime();
        AutomaticChoice cached = capabilities == null ? automaticChoiceWithoutCapabilities
            : automaticChoices.get(capabilities);
        if (cached != null && cached.writes == writes
            && cached.defaultId == defaultId
            && now - cached.readAtNanos < AUTOMATIC_CHOICE_TTL_NANOS) {
            return cached.account;
        }

        long accountId = findAccountForUnboundServer(capabilities);
        ClientAccount account = accountId < 0 ? null : accountDAO.findById(accountId);
        AutomaticAccount automatic = account == null ? null : new AutomaticAccount(account, accountId == defaultId);
        AutomaticChoice choice = new AutomaticChoice(writes, defaultId, now, automatic);
        if (capabilities == null) {
            automaticChoiceWithoutCapabilities = choice;
        } else {
            automaticChoices.put(capabilities, choice);
        }
        return automatic;
    }

    /** An account picked for a server that has none bound. */
    public static final class AutomaticAccount {

        public final ClientAccount account;
        /** True when it's the default account, false when it's the only one the server accepts. */
        public final boolean isDefault;

        AutomaticAccount(ClientAccount account, boolean isDefault) {
            this.account = account;
            this.isDefault = isDefault;
        }
    }

    private static final class AutomaticChoice {

        final long writes;
        final long defaultId;
        final long readAtNanos;
        final AutomaticAccount account;

        AutomaticChoice(long writes, long defaultId, long readAtNanos, AutomaticAccount account) {
            this.writes = writes;
            this.defaultId = defaultId;
            this.readAtNanos = readAtNanos;
            this.account = account;
        }
    }

    private static final class ServerTrust {

        final ServerCapabilities capabilities;
        final long accountId;
        final long writes;
        final long defaultId;
        final long readAtNanos;
        final List<ClientProvider> providers;

        ServerTrust(ServerCapabilities capabilities, long accountId, long writes, long defaultId, long readAtNanos,
            List<ClientProvider> providers) {
            this.capabilities = capabilities;
            this.accountId = accountId;
            this.writes = writes;
            this.defaultId = defaultId;
            this.readAtNanos = readAtNanos;
            this.providers = providers;
        }
    }

    /** The accounts a server says it accepts, by local auth key, auth server or provider name. */
    private static final class AcceptedAccounts {

        private final String fingerprint;
        private final Set<String> authUrls;
        private final Set<String> authHosts;
        private final Set<String> providerNames;

        private AcceptedAccounts(String fingerprint, Set<String> authUrls, Set<String> authHosts,
            Set<String> providerNames) {
            this.fingerprint = fingerprint;
            this.authUrls = authUrls;
            this.authHosts = authHosts;
            this.providerNames = providerNames;
        }

        /** Null when the server says nothing about it. */
        static AcceptedAccounts of(ServerCapabilities capabilities) {
            if (capabilities == null) return null;

            String fingerprint = normalizeFingerprint(capabilities.getLocalAuthPublicKeyFingerprint());

            Set<String> authUrls = new HashSet<>();
            Set<String> authHosts = new HashSet<>();
            for (String url : capabilities.getAcceptedAuthServerUrls()) {
                String normalized = WawelPingPayload.normalizeUrl(url);
                if (normalized != null) {
                    authUrls.add(normalized);
                    String host = extractHost(normalized);
                    if (host != null) {
                        authHosts.add(host);
                    }
                }
            }

            Set<String> providerNames = new HashSet<>();
            for (String providerName : capabilities.getAcceptedProviderNames()) {
                if (providerName != null && !providerName.trim()
                    .isEmpty()) {
                    providerNames.add(
                        providerName.trim()
                            .toLowerCase());
                }
            }

            if (fingerprint == null && authUrls.isEmpty() && providerNames.isEmpty()) {
                return null;
            }
            return new AcceptedAccounts(fingerprint, authUrls, authHosts, providerNames);
        }

        /**
         * The same match as the providers a server is shown to accept: its local auth key, an auth address, a host
         * (a server may advertise another path on the provider's host than the provider uses), or the name.
         */
        boolean accepts(ClientProvider provider) {
            if (fingerprint != null && fingerprint.equals(normalizeFingerprint(provider.getPublicKeyFingerprint()))) {
                return true;
            }
            String authUrl = WawelPingPayload.normalizeUrl(provider.getAuthServerUrl());
            if (authUrl != null && authUrls.contains(authUrl)) {
                return true;
            }
            if (matchesAnyAcceptedHost(authHosts, extractHost(authUrl))
                || matchesAnyAcceptedHost(authHosts, extractHost(provider.getSessionServerUrl()))
                || matchesAnyAcceptedHost(authHosts, extractHost(provider.getApiRoot()))) {
                return true;
            }
            // Compat for older payloads that only have names
            String name = provider.getName();
            return name != null && providerNames.contains(
                name.trim()
                    .toLowerCase());
        }
    }

    // =========================================================================
    // joinServer: redirect to active provider
    // =========================================================================

    /**
     * POST joinServer to the active provider's session URL.
     * Throws authlib exceptions matching vanilla's catch blocks.
     */
    public void joinServer(GameProfile profile, String token, String serverId) throws AuthenticationException {
        ClientProvider provider = this.activeProvider;
        if (provider == null) {
            throw new AuthenticationException("No active WawelAuth provider");
        }
        if (isOfflineProvider(provider)) {
            WawelAuth
                .debug("Offline account selected: skipping joinServer authentication for profile " + profile.getId());
            return;
        }

        JsonObject body = new JsonObject();
        body.addProperty("accessToken", token);
        body.addProperty("selectedProfile", UuidUtil.toUnsigned(profile.getId()));
        body.addProperty("serverId", serverId);

        try {
            httpClient.postJson(provider, provider.sessionUrl("/session/minecraft/join"), body);
            WawelAuth.debug("joinServer succeeded for provider '" + provider.getName() + "'");
        } catch (YggdrasilRequestException e) {
            // Local provider with disabled/unavailable API, let server-side verification handle it
            if (isLikelyLocalProvider(provider) && isLikelyDisabledLocalApiStatus(e.getHttpStatus())) {
                WawelAuth.debug(
                    "Local provider join endpoint returned HTTP " + e.getHttpStatus()
                        + ", continuing to server-side verification");
                return;
            }
            if (e.getHttpStatus() == 403) {
                throw new InvalidCredentialsException(e.getErrorMessage());
            }
            throw new AuthenticationException(e.getErrorMessage());
        } catch (IOException e) {
            if (isLikelyLocalProvider(provider)) {
                WawelAuth.debug(
                    "Local provider join endpoint unavailable (" + e.getClass()
                        .getSimpleName() + "), continuing to server-side verification");
                return;
            }
            throw new AuthenticationUnavailableException(e);
        }
    }

    // =========================================================================
    // Texture verification: connection-scoped
    // =========================================================================

    /** Trusted providers for the current connection. */
    public List<ClientProvider> getTrustedProviders() {
        return trustedProviders;
    }

    /** All trusted public keys for the current connection. */
    public List<PublicKey> getTrustedPublicKeys() {
        return trustedKeys;
    }

    /**
     * Keys for texture signature verification.
     * Provider context key + connection-trusted keys (WA servers often proxy Mojang textures).
     */
    public List<PublicKey> getTextureVerificationKeys() {
        ClientProvider provider = activeProviderContext.get();
        if (provider != null) {
            List<PublicKey> providerKeys = parsePublicKeys(Collections.singletonList(provider));
            if (trustedKeys.isEmpty()) {
                return providerKeys;
            }
            List<PublicKey> allKeys = new ArrayList<>(providerKeys);
            for (PublicKey key : trustedKeys) {
                if (!allKeys.contains(key)) {
                    allKeys.add(key);
                }
            }
            return allKeys;
        }
        return trustedKeys;
    }

    /** Always true, WA servers commonly proxy Mojang-signed textures. */
    public boolean isVanillaTextureTrustAllowed() {
        return true;
    }

    /** Check if a URL's domain is whitelisted by any trusted provider. */
    public boolean isWhitelistedDomain(String url) {
        try {
            URI uri = new URI(url);
            String host = uri.getHost();
            if (host == null) return false;

            // Always allow vanilla Mojang domains
            if (isVanillaDomain(host)) return true;

            // Check the active provider context
            ClientProvider provider = activeProviderContext.get();
            if (provider != null && isHostInProviderDomains(host, provider)) {
                return true;
            }

            // Check connection-trusted providers
            for (ClientProvider trusted : trustedProviders) {
                if (isHostInProviderDomains(host, trusted)) return true;
            }
        } catch (Exception e) {
            WawelAuth.debug("Error checking whitelisted domain for URL '" + url + "': " + e.getMessage());
        }
        return false;
    }

    private static boolean isHostInProviderDomains(String host, ClientProvider provider) {
        List<String> domains = provider.getSkinDomainList();
        for (String domain : domains) {
            if (domain.startsWith(".")) {
                if (host.endsWith(domain)) return true;
            } else {
                if (host.equals(domain)) return true;
            }
        }
        return false;
    }

    // =========================================================================
    // Profile property fetching: active provider context
    // =========================================================================

    public GameProfile fillProfileFromProvider(ClientProvider provider, GameProfile profile, boolean requireSecure) {
        if (profile == null || profile.getId() == null || provider == null) {
            return null;
        }
        if (isOfflineProvider(provider)) {
            return profile;
        }
        return lookupProfileFromProvider(provider, profile, requireSecure);
    }

    public OfflineLocalSkin resolveOfflineLocalSkin(UUID profileId, ClientProvider provider) {
        if (profileId == null || accountDAO == null || provider == null) {
            return null;
        }
        if (!isOfflineProvider(provider)) {
            return null;
        }
        return offlineLocalSkin(profileId);
    }

    public industries.angelic.wawelauth.wawelcore.data.SkinModel resolveOfflineLocalSkinModel(UUID profileId) {
        if (profileId == null || accountDAO == null) return null;
        OfflineLocalSkin localSkin = offlineLocalSkin(profileId);
        return localSkin != null && localSkin.getSkinPath() != null ? localSkin.getSkinModel() : null;
    }

    /** The local skin of the offline account for profileId, or null; see {@link #offlineSkins}. */
    private OfflineLocalSkin offlineLocalSkin(UUID profileId) {
        long writes = accountDAO.writes();
        if (writes < 0) {
            return toOfflineLocalSkin(
                accountDAO.findByProviderAndProfile(BuiltinProviders.OFFLINE_PROVIDER_NAME, profileId));
        }
        long now = System.nanoTime();
        if (writes != offlineSkinsWrites || now - offlineSkinsReadAt > OFFLINE_SKINS_TTL_NANOS) {
            offlineSkins.clear();
            offlineSkinsWrites = writes;
            offlineSkinsReadAt = now;
        }
        return offlineSkins.computeIfAbsent(
            profileId,
            id -> Optional.ofNullable(
                toOfflineLocalSkin(accountDAO.findByProviderAndProfile(BuiltinProviders.OFFLINE_PROVIDER_NAME, id))))
            .orElse(null);
    }

    // =========================================================================
    // Internals
    // =========================================================================

    private void buildTrustedProviders(ClientProvider activeProvider) {
        List<ClientProvider> providers = new ArrayList<>();

        // Provisional trust until server sends WAUTH|CAPS. Always include Mojang
        // for singleplayer, vanilla servers, and the pre-CAPS window. WA servers
        // replace this entirely via applyServerCapabilities.
        if (!isMojangProvider(activeProvider)) {
            ClientProvider mojang = providerDAO.findByName(MOJANG_PROVIDER_NAME);
            if (mojang != null) {
                providers.add(mojang);
            }
        }

        providers.add(activeProvider);

        this.trustedProviders = providers;
        this.trustedKeys = parsePublicKeys(providers);
    }

    List<ClientProvider> buildConnectionTrustedProviders(ClientProvider activeProvider,
        ServerCapabilities capabilities) {
        List<ClientProvider> resolved = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();

        if (capabilities == null || !capabilities.isWawelAuthAdvertised()) {
            if (!isOfflineProvider(activeProvider)) {
                addTrustedProvider(resolved, seen, providerDAO.findByName(MOJANG_PROVIDER_NAME));
            }
            addTrustedProvider(resolved, seen, activeProvider);
        }

        for (ClientProvider provider : resolveTrustedProvidersFromCapabilities(capabilities)) {
            addTrustedProvider(resolved, seen, provider);
        }

        return resolved;
    }

    private static void addTrustedProvider(List<ClientProvider> providers, Set<String> seen, ClientProvider provider) {
        if (provider == null) return;

        String identity = providerIdentity(provider);
        if (!seen.add(identity)) {
            return;
        }
        providers.add(provider);
    }

    private static String providerIdentity(ClientProvider provider) {
        String name = provider.getName();
        if (name != null && !name.trim()
            .isEmpty()) {
            return "name:" + name.trim()
                .toLowerCase();
        }

        String authUrl = ProviderEndpoint.key(provider.getAuthServerUrl());
        if (authUrl != null) {
            return "auth:" + authUrl;
        }

        String fingerprint = normalizeFingerprint(provider.getPublicKeyFingerprint());
        if (fingerprint != null) {
            return "fp:" + fingerprint;
        }

        return "anon:" + System.identityHashCode(provider);
    }

    private List<ClientProvider> resolveTrustedProvidersFromCapabilities(ServerCapabilities capabilities) {
        if (capabilities == null) {
            return Collections.emptyList();
        }

        List<ClientProvider> resolved = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();

        AcceptedAccounts accepted = AcceptedAccounts.of(capabilities);
        if (accepted != null && providerDAO != null) {
            for (ClientProvider provider : providerDAO.listAll()) {
                if (accepted.accepts(provider)) {
                    addTrustedProvider(resolved, seen, provider);
                }
            }
        }

        addTrustedProvider(resolved, seen, buildEphemeralLocalProvider(capabilities));
        List<ClientProvider> own = new ArrayList<>(resolved);
        for (ClientProvider provider : buildEphemeralAcceptedProviders(capabilities)) {
            if (!isCoveredByOwnProvider(provider, own)) {
                addTrustedProvider(resolved, seen, provider);
            }
        }
        return resolved.isEmpty() ? Collections.emptyList() : resolved;
    }

    /**
     * Whether a provider the server told us about is one we already have, so asking it too would only repeat lookups.
     * One with a key or skin domains that ours lacks is kept, as the connection trusts those.
     */
    private static boolean isCoveredByOwnProvider(ClientProvider advertised, List<ClientProvider> ownProviders) {
        String sessionUrl = ProviderEndpoint.key(advertised.getSessionServerUrl());
        if (sessionUrl == null) return false;

        for (ClientProvider own : ownProviders) {
            if (!sessionUrl.equals(ProviderEndpoint.key(own.getSessionServerUrl()))) continue;

            String key = advertised.getPublicKeyBase64();
            if (key != null && !key.equals(own.getPublicKeyBase64())) continue;

            // Mojang's skins only come from the domains that are always allowed, while servers list its API hosts too
            if (isMojangProvider(own) || advertised.getSkinDomainList()
                .stream()
                .allMatch(domain -> isVanillaDomain(domain) || isHostInProviderDomains(domain, own))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isVanillaDomain(String host) {
        for (String domain : VANILLA_SKIN_DOMAINS) {
            if (host.endsWith(domain)) return true;
        }
        return false;
    }

    private static String extractHost(String rawUrl) {
        if (rawUrl == null || rawUrl.trim()
            .isEmpty()) return null;
        try {
            String host = new URI(rawUrl).getHost();
            if (host == null) return null;
            return host.toLowerCase();
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean matchesAnyAcceptedHost(Set<String> acceptedHosts, String candidateHost) {
        if (candidateHost == null || acceptedHosts == null || acceptedHosts.isEmpty()) {
            return false;
        }
        for (String accepted : acceptedHosts) {
            if (hostMatchesAccepted(accepted, candidateHost)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hostMatchesAccepted(String acceptedHost, String candidateHost) {
        if (acceptedHost == null || candidateHost == null) return false;
        String accepted = acceptedHost.toLowerCase();
        String candidate = candidateHost.toLowerCase();
        if (accepted.equals(candidate)) return true;

        // IP literals must match exactly; never treat them as domains.
        if (isIpLiteral(accepted) || isIpLiteral(candidate)) {
            return false;
        }

        // Match only when the candidate falls under the accepted host as a
        // proper subdomain. The old registrable-domain check matched on the
        // last two labels, so sibling subdomains (auth.example.com vs
        // evil.example.com) and shared public suffixes (a.co.uk vs b.co.uk)
        // wrongly compared equal.
        return candidate.endsWith("." + accepted);
    }

    private static boolean isIpLiteral(String host) {
        return host.matches("^[0-9.]+$") || host.contains(":");
    }

    private static ClientProvider buildEphemeralLocalProvider(ServerCapabilities capabilities) {
        if (capabilities == null || !capabilities.isLocalAuthSupported()) {
            return null;
        }

        String apiRoot = WawelPingPayload.normalizeUrl(capabilities.getLocalAuthApiRoot());
        if (apiRoot == null) {
            return null;
        }

        ClientProvider provider = new ClientProvider();
        String fingerprint = normalizeFingerprint(capabilities.getLocalAuthPublicKeyFingerprint());
        provider.setName("local@" + (fingerprint == null ? "runtime" : fingerprint));
        provider.setApiRoot(apiRoot);
        provider.setAuthServerUrl(apiRoot + "/authserver");
        provider.setSessionServerUrl(apiRoot + "/sessionserver");
        provider.setServicesUrl(apiRoot);
        provider.setPublicKeyFingerprint(fingerprint);

        String publicKeyBase64 = capabilities.getLocalAuthPublicKeyBase64();
        if (publicKeyBase64 != null) {
            String trimmed = publicKeyBase64.trim();
            if (!trimmed.isEmpty()) {
                provider.setPublicKeyBase64(trimmed);
            }
        }

        List<String> skinDomains = capabilities.getLocalAuthSkinDomains();
        if (skinDomains != null && !skinDomains.isEmpty()) {
            JsonArray arr = new JsonArray();
            for (String domain : skinDomains) {
                if (domain != null) {
                    String trimmed = domain.trim();
                    if (!trimmed.isEmpty()) {
                        arr.add(new JsonPrimitive(trimmed));
                    }
                }
            }
            provider.setSkinDomains(arr.toString());
        }

        return provider;
    }

    private static List<ClientProvider> buildEphemeralAcceptedProviders(ServerCapabilities capabilities) {
        if (capabilities == null || capabilities.getAcceptedProviders()
            .isEmpty()) {
            return Collections.emptyList();
        }

        List<ClientProvider> providers = new ArrayList<>();
        String localAuthUrl = null;
        String localApiRoot = WawelPingPayload.normalizeUrl(capabilities.getLocalAuthApiRoot());
        if (localApiRoot != null) {
            localAuthUrl = localApiRoot + "/authserver";
        }

        for (ServerCapabilities.AcceptedProviderDescriptor descriptor : capabilities.getAcceptedProviders()) {
            if (descriptor == null) {
                continue;
            }

            String authUrl = WawelPingPayload.normalizeUrl(descriptor.getAuthServerUrl());
            if (authUrl != null && authUrl.equals(localAuthUrl)) {
                continue;
            }

            ClientProvider provider = new ClientProvider();
            provider.setApiRoot(WawelPingPayload.normalizeUrl(descriptor.getApiRoot()));
            provider.setAuthServerUrl(authUrl);
            provider.setSessionServerUrl(WawelPingPayload.normalizeUrl(descriptor.getSessionServerUrl()));
            provider.setServicesUrl(WawelPingPayload.normalizeUrl(descriptor.getServicesUrl()));
            String publicKey = descriptor.getSignaturePublicKeyBase64();
            if (publicKey != null && !publicKey.trim()
                .isEmpty()) {
                provider.setPublicKeyBase64(publicKey.trim());
            }
            provider.setManualEntry(false);

            List<String> skinDomains = descriptor.getSkinDomains();
            if (skinDomains != null && !skinDomains.isEmpty()) {
                JsonArray arr = new JsonArray();
                for (String domain : skinDomains) {
                    if (domain == null) {
                        continue;
                    }
                    String trimmed = domain.trim();
                    if (!trimmed.isEmpty()) {
                        arr.add(new JsonPrimitive(trimmed));
                    }
                }
                if (arr.size() > 0) {
                    provider.setSkinDomains(arr.toString());
                }
            }

            providers.add(provider);
        }

        return providers;
    }

    private static List<PublicKey> parsePublicKeys(List<ClientProvider> providers) {
        List<PublicKey> keys = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (ClientProvider provider : providers) {
            String keyBase64 = provider.getPublicKeyBase64();
            if (keyBase64 == null || keyBase64.isEmpty()) continue;
            if (!seen.add(keyBase64)) continue;
            try {
                byte[] keyBytes = Base64Decoding.decode(keyBase64);
                X509EncodedKeySpec spec = new X509EncodedKeySpec(keyBytes);
                KeyFactory kf = KeyFactory.getInstance("RSA");
                keys.add(kf.generatePublic(spec));
            } catch (Exception e) {
                WawelAuth
                    .debug("Failed to parse public key for provider '" + provider.getName() + "': " + e.getMessage());
            }
        }
        return keys;
    }

    private static boolean isLikelyDisabledLocalApiStatus(int status) {
        return status == 400 || status == 404
            || status == 405
            || status == 500
            || status == 501
            || status == 502
            || status == 503;
    }

    private static boolean isLikelyLocalProvider(ClientProvider provider) {
        if (provider == null || provider.getApiRoot() == null) {
            return false;
        }
        try {
            URI uri = new URI(provider.getApiRoot());
            String host = uri.getHost();
            if (host == null) return false;
            if ("localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "::1".equals(host)) {
                return true;
            }
            // RFC1918 / loopback ranges
            if (host.startsWith("10.") || host.startsWith("192.168.") || host.startsWith("127.")) {
                return true;
            }
            if (host.matches("^172\\.(1[6-9]|2\\d|3[0-1])\\..*")) {
                return true;
            }
            return false;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean isMojangProvider(ClientProvider provider) {
        return provider != null && BuiltinProviders.isMojangProvider(provider.getName());
    }

    private static boolean isOfflineProvider(ClientProvider provider) {
        return provider != null && BuiltinProviders.isOfflineProvider(provider.getName());
    }

    private static OfflineLocalSkin toOfflineLocalSkin(ClientAccount account) {
        if (account == null || !BuiltinProviders.isOfflineProvider(account.getProviderName())) {
            return null;
        }

        String skinPath = StringUtil.trimToNull(account.getLocalSkinPath());
        String capePath = StringUtil.trimToNull(account.getLocalCapePath());
        if (skinPath == null && capePath == null) {
            return null;
        }

        return new OfflineLocalSkin(
            skinPath,
            account.getLocalSkinModel() != null ? account.getLocalSkinModel()
                : industries.angelic.wawelauth.wawelcore.data.SkinModel.CLASSIC,
            capePath);
    }

    private static String normalizeFingerprint(String fingerprint) {
        if (fingerprint == null) return null;
        String trimmed = fingerprint.trim();
        return trimmed.isEmpty() ? null : trimmed.toLowerCase();
    }

    private GameProfile lookupProfileFromProvider(ClientProvider provider, GameProfile profile, boolean requireSecure) {
        if (isOfflineProvider(provider)) {
            return profile;
        }
        String cacheKey = buildProfileCacheKey(provider, profile.getId(), requireSecure);
        GameProfile cached = profileCache.get(cacheKey);
        if (cached != null) {
            return cached;
        }

        if (Minecraft.getMinecraft()
            .func_152345_ab()) { // Minecraft.isCallingFromMinecraftThread
            queueProfileFetch(provider, profile, requireSecure, cacheKey);
            return profile;
        }

        GameProfile fetched = fetchProfileFromProvider(provider, profile, requireSecure);
        if (hasProperties(fetched)) {
            String altKey = buildProfileCacheKey(provider, profile.getId(), !requireSecure);
            cacheFetchedProfile(cacheKey, altKey, fetched, requireSecure);
        }
        return fetched;
    }

    private void queueProfileFetch(ClientProvider provider, GameProfile profile, boolean requireSecure,
        String cacheKey) {
        if (profileFetchInFlight.putIfAbsent(cacheKey, Boolean.TRUE) != null) {
            return;
        }

        final UUID profileId = profile.getId();
        final String profileName = profile.getName();

        profileFetchExecutor.submit(() -> {
            try {
                GameProfile probe = new GameProfile(profileId, profileName);
                GameProfile fetched = fetchProfileFromProvider(provider, probe, requireSecure);
                if (hasProperties(fetched)) {
                    String altKey = buildProfileCacheKey(provider, profileId, !requireSecure);
                    cacheFetchedProfile(cacheKey, altKey, fetched, requireSecure);
                } else {
                    // Cache the unfilled profile to prevent repeated fetch attempts.
                    // Cleared on disconnect and by invalidateProfileCache (texture TTL expiry / upload).
                    profileCache.putIfAbsent(cacheKey, probe);
                }
            } catch (Exception e) {
                WawelAuth.debug("Background profile fetch failed: " + e.getMessage());
                // Cache the original profile to suppress further fetch attempts until invalidation.
                profileCache.putIfAbsent(cacheKey, new GameProfile(profileId, profileName));
            } finally {
                profileFetchInFlight.remove(cacheKey);
            }
        });
    }

    private static String buildProfileCacheKey(ClientProvider provider, UUID profileId, boolean requireSecure) {
        String providerKey = provider.getName();
        if (providerKey == null || providerKey.trim()
            .isEmpty()) {
            providerKey = WawelPingPayload.normalizeUrl(provider.getSessionServerUrl());
        }
        if (providerKey == null || providerKey.trim()
            .isEmpty()) {
            providerKey = "provider@" + System.identityHashCode(provider);
        }
        return buildProfileCacheKey("provider:" + providerKey, profileId, requireSecure);
    }

    private static String buildProfileCacheKey(String sourceKey, UUID profileId, boolean requireSecure) {
        return sourceKey + "|" + UuidUtil.toUnsigned(profileId) + "|" + (requireSecure ? "S" : "U");
    }

    static void putFetchedProfileInCache(java.util.Map<String, GameProfile> cache, String cacheKey, String altKey,
        GameProfile fetched, boolean requireSecure) {
        if (cache == null || cacheKey == null || !hasProperties(fetched)) {
            return;
        }

        cache.put(cacheKey, fetched);

        // Signed can satisfy unsigned lookups, not the other way around
        if (requireSecure && altKey != null) {
            cache.putIfAbsent(altKey, fetched);
        }
    }

    private void cacheFetchedProfile(String cacheKey, String altKey, GameProfile fetched, boolean requireSecure) {
        putFetchedProfileInCache(profileCache, cacheKey, altKey, fetched, requireSecure);
    }

    private static boolean hasProperties(GameProfile profile) {
        return profile != null && !profile.getProperties()
            .isEmpty();
    }

    public static final class OfflineLocalSkin {

        private final String skinPath;
        private final industries.angelic.wawelauth.wawelcore.data.SkinModel skinModel;
        private final String capePath;

        private OfflineLocalSkin(String skinPath, industries.angelic.wawelauth.wawelcore.data.SkinModel skinModel,
            String capePath) {
            this.skinPath = skinPath;
            this.skinModel = skinModel;
            this.capePath = capePath;
        }

        public String getSkinPath() {
            return skinPath;
        }

        public industries.angelic.wawelauth.wawelcore.data.SkinModel getSkinModel() {
            return skinModel;
        }

        public String getCapePath() {
            return capePath;
        }
    }

    private GameProfile fetchProfileFromProvider(ClientProvider provider, GameProfile profile, boolean requireSecure) {
        if (isOfflineProvider(provider)) {
            return profile;
        }
        try {
            String uuid = UuidUtil.toUnsigned(profile.getId());
            String url = provider.sessionUrl("/session/minecraft/profile/" + uuid);
            if (requireSecure) {
                url += "?unsigned=false";
            }

            WawelAuth.debug(
                "Fetching profile properties for " + profile.getId()
                    + " from provider '"
                    + provider.getName()
                    + "' using proxy "
                    + industries.angelic.wawelauth.wawelclient.http.ProviderProxySupport
                        .describeProxySettings(provider.getProxySettings()));
            JsonObject response = httpClient.getJson(provider, url);
            return buildProfileFromJson(profile, response);
        } catch (Exception e) {
            WawelAuth.debug(
                "Failed to fill profile properties from provider '" + provider.getName() + "': " + e.getMessage());
            if (MOJANG_PROVIDER_NAME.equals(provider.getName())) {
                return null; // Mojang: fall through to vanilla (same endpoint)
            }
            // Non-Mojang: re-throw so mixin sees failure and callers retry
            throw new RuntimeException("Provider profile fetch failed: " + provider.getName(), e);
        }
    }

    private static GameProfile buildProfileFromJson(GameProfile original, JsonObject response) {
        if (original == null || response == null) return null;

        UUID profileId = original.getId();
        String name = response.has("name") ? response.get("name")
            .getAsString() : original.getName();
        GameProfile filled = new GameProfile(profileId, name);

        if (response.has("properties") && response.get("properties")
            .isJsonArray()) {
            JsonArray props = response.getAsJsonArray("properties");
            for (JsonElement elem : props) {
                JsonObject prop = elem.getAsJsonObject();
                String propName = prop.get("name")
                    .getAsString();
                String propValue = prop.get("value")
                    .getAsString();
                if (prop.has("signature") && !prop.get("signature")
                    .isJsonNull()) {
                    filled.getProperties()
                        .put(
                            propName,
                            new Property(
                                propName,
                                propValue,
                                prop.get("signature")
                                    .getAsString()));
                } else {
                    filled.getProperties()
                        .put(propName, new Property(propName, propValue));
                }
            }
        }

        return filled;
    }
}
