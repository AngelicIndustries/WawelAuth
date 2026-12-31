package industries.angelic.wawelauth.wawelclient;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.oauth.DeviceAuthorization;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;

/** Online destinations from the player's own registry. Server announcements can only filter these. */
public final class TrustedProvider {

    private final String name, root, auth, session;

    public TrustedProvider(String name, String root) {
        this(name, root, ProviderEndpoint.key(root) + "/authserver", ProviderEndpoint.key(root) + "/sessionserver");
    }

    private TrustedProvider(String name, String root, String auth, String session) {
        if (name == null || name.trim()
            .isEmpty()) throw new IllegalArgumentException("Missing provider name");
        this.name = name;
        this.root = endpoint(root);
        this.auth = endpoint(auth);
        this.session = endpoint(session);
    }

    private static String endpoint(String value) {
        String key = ProviderEndpoint.key(value);
        if (key == null) throw new IllegalArgumentException("Missing provider endpoint");
        URI uri = URI.create(key);
        if (uri.getRawQuery() != null || uri.getRawFragment() != null
            || (!"https".equals(uri.getScheme()) && !"127.0.0.1".equals(uri.getHost())
                && !"[::1]".equals(uri.getHost())))
            throw new IllegalArgumentException("Provider requires HTTPS");
        return key;
    }

    static TrustedProvider from(ClientProvider provider) {
        if (provider == null || BuiltinProviders.isOfflineProvider(provider.getName())) return null;
        try {
            return new TrustedProvider(
                provider.getName(),
                provider.getApiRoot() == null ? provider.getAuthServerUrl() : provider.getApiRoot(),
                provider.getAuthServerUrl(),
                provider.getSessionServerUrl());
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    public static List<TrustedProvider> configured(ProviderRegistry registry) {
        List<TrustedProvider> results = new ArrayList<>();
        for (ClientProvider p : registry.listProviders()) {
            TrustedProvider item = from(registry.applyRuntimeOverrides(p));
            if (item != null) results.add(item);
        }
        return results;
    }

    public String name() {
        return name;
    }

    public String apiRoot() {
        return root;
    }

    public String issuer() {
        return session;
    }

    public String auth() {
        return auth;
    }

    public DeviceAuthorization.Provider browser() {
        return DeviceAuthorization.Provider.forRoot(root);
    }

    public boolean acceptedBy(ServerCapabilities server) {
        return server.getAcceptedProviders()
            .stream()
            .anyMatch(
                remote -> session.equals(ProviderEndpoint.key(remote.getSessionServerUrl()))
                    && auth.equals(ProviderEndpoint.key(remote.getAuthServerUrl())));
    }

    public boolean sameEndpoints(TrustedProvider other) {
        return other != null && session.equals(other.session) && auth.equals(other.auth) && root.equals(other.root);
    }
}
