package industries.angelic.wawelauth.wawelclient;

import java.net.URI;
import java.util.List;
import java.util.Locale;

import com.google.gson.JsonArray;
import com.google.gson.JsonPrimitive;

import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.storage.ClientProviderDAO;
import industries.angelic.wawelauth.wawelcore.ping.WawelPingPayload;

/**
 * Resolves/creates deterministic local-auth providers from live server
 * capability payloads.
 * <p>
 * Identity is tied to public-key fingerprint, not server address.
 */
public final class LocalAuthProviderResolver {

    private final ClientProviderDAO providerDAO;

    public LocalAuthProviderResolver(ClientProviderDAO providerDAO) {
        this.providerDAO = providerDAO;
    }

    /**
     * McHarness uses this entry point for its disposable servers. Interactive setup goes through LocalProviderTrust.
     * <p>
     * Existing providers are reused by matching public key, regardless of name.
     */
    public ClientProvider resolveOrCreate(ServerCapabilities capabilities) {
        if (capabilities == null || !capabilities.isLocalAuthSupported()) {
            throw new IllegalArgumentException("Server does not advertise local auth support.");
        }

        String apiRoot = WawelPingPayload.normalizeUrl(capabilities.getLocalAuthApiRoot());
        String fingerprint = requiredFingerprint(capabilities);
        String publicKeyBase64 = normalizeString(capabilities.getLocalAuthPublicKeyBase64());

        if (apiRoot == null || fingerprint == null) {
            throw new IllegalArgumentException("Local auth metadata is incomplete (missing apiRoot or fingerprint).");
        }

        ClientProvider provider = findByPublicKey(publicKeyBase64, fingerprint);
        if (provider == null) {
            String providerName = resolveProviderName(apiRoot, fingerprint, null);
            provider = createProvider(providerName, apiRoot, fingerprint, publicKeyBase64, capabilities);
            providerDAO.create(provider);
            return provider;
        }

        String providerName = provider.getName();
        String desiredProviderName = resolveProviderName(apiRoot, fingerprint, providerName);
        if (isGeneratedNameForLocalAuth(providerName, apiRoot, fingerprint)
            && !desiredProviderName.equals(providerName)) {
            providerDAO.rename(providerName, desiredProviderName);
            provider.setName(desiredProviderName);
            providerName = desiredProviderName;
        }

        boolean dirty = false;
        if (provider.isManualEntry() && isGeneratedNameForLocalAuth(providerName, apiRoot, fingerprint)) {
            provider.setManualEntry(false);
            dirty = true;
        }
        if (!apiRoot.equals(WawelPingPayload.normalizeUrl(provider.getApiRoot()))) {
            provider.setApiRoot(apiRoot);
            dirty = true;
        }
        String authUrl = apiRoot + "/authserver";
        if (!authUrl.equals(WawelPingPayload.normalizeUrl(provider.getAuthServerUrl()))) {
            provider.setAuthServerUrl(authUrl);
            dirty = true;
        }
        String sessionUrl = apiRoot + "/sessionserver";
        if (!sessionUrl.equals(WawelPingPayload.normalizeUrl(provider.getSessionServerUrl()))) {
            provider.setSessionServerUrl(sessionUrl);
            dirty = true;
        }
        String servicesUrl = apiRoot;
        if (!servicesUrl.equals(WawelPingPayload.normalizeUrl(provider.getServicesUrl()))) {
            provider.setServicesUrl(servicesUrl);
            dirty = true;
        }

        if (!fingerprint.equals(normalizeFingerprint(provider.getPublicKeyFingerprint()))) {
            provider.setPublicKeyFingerprint(fingerprint);
            dirty = true;
        }
        if (publicKeyBase64 != null && !publicKeyBase64.equals(normalizeString(provider.getPublicKeyBase64()))) {
            provider.setPublicKeyBase64(publicKeyBase64);
            dirty = true;
        }

        String skinDomainsJson = skinDomainsToJson(capabilities.getLocalAuthSkinDomains());
        if (!skinDomainsJson.equals(normalizeString(provider.getSkinDomains()))) {
            provider.setSkinDomains(skinDomainsJson);
            dirty = true;
        }

        if (dirty) {
            providerDAO.update(provider);
        }
        return provider;
    }

    public static boolean isLocalAuthProvider(ClientProvider provider) {
        if (provider == null) {
            return false;
        }

        String apiRoot = WawelPingPayload.normalizeUrl(provider.getApiRoot());
        String fingerprint = normalizeFingerprint(provider.getPublicKeyFingerprint());
        if (apiRoot == null || fingerprint == null) {
            return false;
        }

        String authExpected = apiRoot + "/authserver";
        String sessionExpected = apiRoot + "/sessionserver";
        String auth = WawelPingPayload.normalizeUrl(provider.getAuthServerUrl());
        String session = WawelPingPayload.normalizeUrl(provider.getSessionServerUrl());
        return authExpected.equals(auth) && sessionExpected.equals(session);
    }

    private ClientProvider findByPublicKey(String publicKeyBase64, String fingerprint) {
        for (ClientProvider provider : providerDAO.listAll()) {
            if (publicKeyBase64 != null && publicKeyBase64.equals(normalizeString(provider.getPublicKeyBase64()))) {
                return provider;
            }
            if (fingerprint.equals(normalizeFingerprint(provider.getPublicKeyFingerprint()))) {
                return provider;
            }
        }
        return null;
    }

    String resolveProviderName(String apiRoot, String fingerprint, String currentName) {
        String baseName = buildGeneratedProviderBaseName(apiRoot, fingerprint);

        for (int i = 1; i < 200; i++) {
            String candidate = i == 1 ? baseName : baseName + "-" + i;
            if (candidate.equals(currentName) || providerDAO.findByName(candidate) == null) {
                return candidate;
            }
        }

        throw new IllegalStateException("Could not allocate local provider name for API root.");
    }

    // GalleryFixture also uses this factory to seed synthetic profiles without contacting an issuer.
    private static ClientProvider createProvider(String providerName, String apiRoot, String fingerprint,
        String publicKeyBase64, ServerCapabilities capabilities) {
        ClientProvider provider = ProviderRegistry.customProvider(providerName, apiRoot, false);
        provider.setSkinDomains(skinDomainsToJson(capabilities.getLocalAuthSkinDomains()));
        provider.setPublicKeyFingerprint(fingerprint);
        provider.setPublicKeyBase64(publicKeyBase64);
        return provider;
    }

    private static String skinDomainsToJson(List<String> domains) {
        JsonArray array = new JsonArray();
        if (domains != null) {
            for (String domain : domains) {
                String normalized = normalizeString(domain);
                if (normalized != null) {
                    array.add(new JsonPrimitive(normalized));
                }
            }
        }
        return array.toString();
    }

    private static boolean isGeneratedNameForLocalAuth(String providerName, String apiRoot, String fingerprint) {
        if (providerName == null) {
            return false;
        }

        String currentBaseName = buildGeneratedProviderBaseName(apiRoot, fingerprint);
        if (matchesGeneratedPattern(providerName, currentBaseName)) {
            return true;
        }

        if (fingerprint == null) {
            return false;
        }
        String legacySuffix = fingerprint.length() > 12 ? fingerprint.substring(0, 12) : fingerprint;
        String legacyBaseName = "LocalAuth-" + legacySuffix;
        return matchesGeneratedPattern(providerName, legacyBaseName);
    }

    private static boolean matchesGeneratedPattern(String providerName, String baseName) {
        if (providerName == null || baseName == null) {
            return false;
        }
        return providerName.equals(baseName) || providerName.startsWith(baseName + "-");
    }

    private static String buildGeneratedProviderBaseName(String apiRoot, String fingerprint) {
        String domain = extractDomain(apiRoot);
        if (domain != null) {
            return "WawelAuth@" + domain;
        }
        if (fingerprint != null) {
            String suffix = fingerprint.length() > 12 ? fingerprint.substring(0, 12) : fingerprint;
            return "LocalAuth-" + suffix;
        }
        return "WawelAuth@local";
    }

    private static String extractDomain(String apiRoot) {
        String normalized = normalizeString(apiRoot);
        if (normalized == null) {
            return null;
        }
        try {
            URI uri = URI.create(normalized);
            String host = normalizeString(uri.getHost());
            return host != null ? host.toLowerCase(Locale.ROOT) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String normalizeString(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String normalizeFingerprint(String value) {
        String normalized = normalizeString(value);
        return normalized == null ? null : normalized.toLowerCase(Locale.ROOT);
    }

    private static String requiredFingerprint(ServerCapabilities capabilities) {
        if (capabilities == null) {
            return null;
        }
        return normalizeFingerprint(capabilities.getLocalAuthPublicKeyFingerprint());
    }
}
