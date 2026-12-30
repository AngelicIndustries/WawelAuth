package industries.angelic.wawelauth.client.picker;

import java.net.URI;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Advertised account acceptance, including legacy names. Never use the host heuristic to attribute a profile. */
public final class AcceptedAccounts {

    private final String fingerprint;
    private final Set<String> sessionUrls = new HashSet<>();
    private final Set<String> authUrls = new HashSet<>();
    private final Set<String> authHosts = new HashSet<>();
    private final Set<String> providerNames = new HashSet<>();

    public AcceptedAccounts(String fingerprint, List<String> normalizedUrls, List<String> names) {
        this(fingerprint, normalizedUrls, names, java.util.Collections.emptyList());
    }

    /** Session keys preserve path case. Only legacy auth-only entries participate in host matching. */
    public AcceptedAccounts(String fingerprint, List<String> normalizedUrls, List<String> names,
        List<String> normalizedSessions) {
        this.fingerprint = key(fingerprint);
        sessionUrls.addAll(normalizedSessions);
        for (String url : normalizedUrls) {
            if (url == null) continue;
            authUrls.add(url);
            String host = host(url);
            if (host != null) authHosts.add(host);
        }
        for (String name : names) {
            String normalized = key(name);
            if (normalized != null) providerNames.add(normalized);
        }
    }

    public boolean known() {
        return fingerprint != null || !sessionUrls.isEmpty() || !authUrls.isEmpty() || !providerNames.isEmpty();
    }

    public boolean accepts(String providerKey, String normalizedAuthUrl, String sessionUrl, String apiRoot,
        String name) {
        return fingerprint != null && fingerprint.equals(key(providerKey)) || sessionUrls.contains(sessionUrl)
            || authUrls.contains(normalizedAuthUrl)
            || acceptsHost(normalizedAuthUrl)
            || acceptsHost(sessionUrl)
            || acceptsHost(apiRoot)
            || providerNames.contains(key(name));
    }

    private boolean acceptsHost(String url) {
        if (authHosts.isEmpty()) return false;
        String candidate = host(url);
        if (candidate == null) return false;
        if (authHosts.contains(candidate)) return true;
        if (isIpLiteral(candidate)) return false;
        for (String accepted : authHosts) {
            // Only a proper subdomain qualifies. Siblings and IP suffixes do not.
            if (!isIpLiteral(accepted) && candidate.endsWith("." + accepted)) return true;
        }
        return false;
    }

    private static boolean isIpLiteral(String host) {
        return host.matches("^[0-9.]+$") || host.contains(":");
    }

    private static String host(String url) {
        if (url == null) return null;
        try {
            return key(
                URI.create(url)
                    .getHost());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static String key(String value) {
        return value == null || value.trim()
            .isEmpty() ? null
                : value.trim()
                    .toLowerCase(Locale.ROOT);
    }
}
