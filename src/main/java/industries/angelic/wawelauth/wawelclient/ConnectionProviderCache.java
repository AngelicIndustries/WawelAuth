package industries.angelic.wawelauth.wawelclient;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;

/**
 * Providers advertised by the current backend. Cleared on transfer or disconnect.
 * Thread-safe.
 */
public class ConnectionProviderCache {

    private volatile List<ClientProvider> providers = Collections.emptyList();
    private final ConcurrentHashMap<UUID, ClientProvider> playerProviders = new ConcurrentHashMap<>();
    private volatile boolean serverNameLookup;

    /** Begin a new capability announcement. Player mappings follow separately. */
    public void setProviders(List<ClientProvider> providers) {
        clear();
        this.providers = providers != null ? new CopyOnWriteArrayList<>(providers) : Collections.emptyList();
    }

    /** Default provider for the current connection, or null if vanilla/disconnected. */
    public ClientProvider getDefaultProvider() {
        List<ClientProvider> current = this.providers;
        return current.isEmpty() ? null : current.get(0);
    }

    /**
     * Get all providers for the current connection.
     */
    public List<ClientProvider> getProviders() {
        return Collections.unmodifiableList(providers);
    }

    /** Associate a player UUID with the provider that authenticated them. */
    public void associatePlayer(UUID playerUuid, ClientProvider provider) {
        if (playerUuid == null || provider == null) return;
        playerProviders.put(playerUuid, provider);
    }

    /** Get the provider associated with a player, or null. */
    public ClientProvider getPlayerProvider(UUID playerUuid) {
        if (playerUuid == null) return null;
        return playerProviders.get(playerUuid);
    }

    /** Find a provider by session server URL, or null. */
    public ClientProvider findBySessionServerUrl(String sessionServerUrl) {
        String target = ProviderEndpoint.key(sessionServerUrl);
        if (target == null) return null;
        for (ClientProvider provider : providers) {
            if (target.equals(ProviderEndpoint.key(provider.getSessionServerUrl()))
                || target.equals(ProviderEndpoint.sessionKeyFromRoot(provider.getApiRoot()))) {
                return provider;
            }
        }
        return null;
    }

    /** Find a provider by public key fingerprint, or null. */
    public ClientProvider findByPublicKeyFingerprint(String fingerprint) {
        if (fingerprint == null || fingerprint.trim()
            .isEmpty()) return null;
        String normalized = fingerprint.trim()
            .toLowerCase();
        for (ClientProvider provider : providers) {
            String providerFingerprint = provider.getPublicKeyFingerprint();
            if (providerFingerprint != null && normalized.equals(
                providerFingerprint.trim()
                    .toLowerCase())) {
                return provider;
            }
        }
        return null;
    }

    /** Whether the server answers which of its players a name belongs to. */
    public boolean hasServerNameLookup() {
        return serverNameLookup;
    }

    public void setServerNameLookup(boolean serverNameLookup) {
        this.serverNameLookup = serverNameLookup;
    }

    /**
     * Whether this cache has providers (i.e. connected to a WA server).
     */
    public boolean isActive() {
        return !providers.isEmpty();
    }

    /**
     * Clear all state. Called on disconnect.
     */
    public void clear() {
        providers = Collections.emptyList();
        playerProviders.clear();
        serverNameLookup = false;
    }
}
