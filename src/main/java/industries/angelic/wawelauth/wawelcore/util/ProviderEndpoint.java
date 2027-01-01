package industries.angelic.wawelauth.wawelcore.util;

import java.net.URI;
import java.util.Locale;

/** Built-in endpoints and comparison keys. Keep configured URLs intact for storage and requests. */
public final class ProviderEndpoint {

    // authlib-injector rewrites complete URL literals to the launcher's provider. WA's explicit
    // Microsoft account and server issuer must keep their own endpoints across launcher changes.
    public static final String MOJANG_AUTH = "https://".concat("authserver.mojang.com");
    public static final String MOJANG_SESSION = "https://".concat("sessionserver.mojang.com");
    public static final String MINECRAFT_SERVICES = "https://".concat("api.minecraftservices.com");

    private ProviderEndpoint() {}

    public static String key(String url) {
        return key(url, "");
    }

    public static String sessionKeyFromRoot(String apiRoot) {
        return key(apiRoot, "/sessionserver");
    }

    /** Fallback configuration permits a bare host and defaults it to HTTPS. */
    public static String configuredKey(String url) {
        if (url == null) return null;
        String value = url.trim();
        if (value.isEmpty()) return null;
        return key(value.contains("://") ? value : "https://" + value);
    }

    private static String key(String url, String suffix) {
        if (url == null || url.trim()
            .isEmpty()) return null;
        URI uri;
        try {
            uri = URI.create(url.trim());
        } catch (IllegalArgumentException invalid) {
            return null;
        }
        String scheme = uri.getScheme();
        if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) return null;
        if (uri.getHost() == null || uri.getRawUserInfo() != null) return null;

        // A single host can serve several providers distinguished only by path case.
        String path = uri.getRawPath();
        int end = path.length();
        while (end > 0 && path.charAt(end - 1) == '/') end--;
        StringBuilder result = new StringBuilder(scheme.toLowerCase(Locale.ROOT)).append("://")
            .append(
                uri.getRawAuthority()
                    .toLowerCase(Locale.ROOT))
            .append(path, 0, end)
            .append(suffix);
        if (uri.getRawQuery() != null) result.append('?')
            .append(uri.getRawQuery());
        if (uri.getRawFragment() != null) result.append('#')
            .append(uri.getRawFragment());
        return result.toString();
    }
}
