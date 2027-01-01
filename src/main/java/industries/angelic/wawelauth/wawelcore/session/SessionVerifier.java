package industries.angelic.wawelauth.wawelcore.session;

import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.data.UuidUtil;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;

/** Blocking session lookup. Run on a login worker, never on the network or game thread. */
public final class SessionVerifier {

    @FunctionalInterface
    public interface Local {

        Map<String, Object> consume(String username, String serverId);
    }

    /** Only a successful hasJoined check produces this result. Public profile lookup cannot establish identity. */
    public static final class Verified {

        // Kept inside the session package so an adapter cannot pair this result with another login.
        final String serverId;
        public final SessionProfile profile;
        public final String issuer;
        public final String sessionUrl;
        public final String providerName;

        private Verified(String serverId, SessionProfile profile, String issuer, String sessionUrl,
            String providerName) {
            this.serverId = serverId;
            this.profile = profile;
            this.issuer = issuer;
            this.sessionUrl = sessionUrl;
            this.providerName = providerName;
        }
    }

    private final Consumer<String> debug;

    private final boolean proxy;

    public SessionVerifier(Consumer<String> debug) {
        this(debug, false);
    }

    public static SessionVerifier forProxy(Consumer<String> debug) {
        return new SessionVerifier(debug, true);
    }

    private SessionVerifier(Consumer<String> debug, boolean proxy) {
        this.proxy = proxy;
        this.debug = debug;
    }

    /** Try the embedded service once, then the configured session servers in order. */
    public Verified verify(String username, String serverId, Local local, String localUrl,
        List<FallbackServer> servers) {
        return verify(username, serverId, local, localUrl, servers, null);
    }

    public Verified verify(String username, String serverId, Local local, String localUrl, List<FallbackServer> servers,
        String clientIp) {
        if (username == null || username.isEmpty() || serverId == null || serverId.isEmpty()) return null;
        if (local != null) {
            SessionProfile profile = SessionProfile.local(local.consume(username, serverId), username);
            if (profile != null) return new Verified(serverId, profile, "local", localUrl, "local");
        }
        return verifyFallbacks(username, serverId, servers, clientIp);
    }

    public Verified verifyFallbacks(String username, String serverId, List<FallbackServer> servers) {
        return verifyFallbacks(username, serverId, servers, null);
    }

    /** Forward a client address only when the host has explicitly enabled its IP check. */
    public Verified verifyFallbacks(String username, String serverId, List<FallbackServer> servers, String clientIp) {
        if (username == null || username.isEmpty() || serverId == null || serverId.isEmpty() || servers == null)
            return null;
        for (FallbackServer server : servers) {
            if (server == null || !server.isEnabled()) continue;
            String url = sessionUrl(server.getSessionServerUrl());
            if (url == null) continue;
            String name = SessionProfile.trimmed(server.getName());
            String label = name == null ? url : name;
            try {
                debug.accept("Trying fallback hasJoined: " + label);
                String query = "?username=" + URLEncoder.encode(username, "UTF-8")
                    + "&serverId="
                    + URLEncoder.encode(serverId, "UTF-8");
                if (clientIp != null) query += "&ip=" + URLEncoder.encode(clientIp, "UTF-8");
                SessionProfile profile = fetch(basePath(url) + "/hasJoined" + query, username);
                if (profile != null) {
                    debug.accept("Fallback hasJoined hit: " + label);
                    return new Verified(serverId, profile, ProviderEndpoint.key(url), url, name);
                }
            } catch (IOException unavailable) {
                debug.accept("Fallback hasJoined unavailable for " + label);
            }
        }
        return null;
    }

    /** Fetch public properties for an already known player, e.g. a LAN host. */
    public SessionProfile profile(String sessionServerUrl, UUID id, String name) {
        String base = minecraftBase(sessionServerUrl);
        if (base == null || id == null) return null;
        try {
            return fetch(base + "/profile/" + UuidUtil.toUnsigned(id) + "?unsigned=false", name);
        } catch (IOException unavailable) {
            debug.accept("Profile unavailable from " + base);
            return null;
        }
    }

    private static String sessionUrl(String raw) {
        String value = SessionProfile.trimmed(raw);
        if (value == null) return null;
        if (!value.contains("://")) value = "https://" + value;
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == '/') end--;
        String url = value.substring(0, end);
        return ProviderEndpoint.key(url) == null ? null : url;
    }

    public static String minecraftBase(String configured) {
        String url = sessionUrl(configured);
        return url == null ? null : basePath(url);
    }

    private static String basePath(String url) {
        if (url.endsWith("/session/minecraft")) return url;
        if (url.endsWith("/session")) return url + "/minecraft";
        return url + "/session/minecraft";
    }

    private SessionProfile fetch(String url, String name) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        try {
            if (proxy) connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(proxy ? 2000 : 10_000);
            connection.setReadTimeout(proxy ? 3000 : 10_000);
            connection.setRequestMethod("GET");
            int status = connection.getResponseCode();
            if (status != 200) {
                if (status != 204 && status != 403 && status != 404)
                    debug.accept("Session server returned HTTP " + status);
                return null;
            }
            try (InputStreamReader input = new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8)) {
                JsonElement body = new JsonParser().parse(input);
                return body.isJsonObject() ? SessionProfile.remote(body.getAsJsonObject(), name) : null;
            } catch (JsonParseException invalid) {
                debug.accept("Session server returned invalid JSON");
                return null;
            }
        } finally {
            connection.disconnect();
        }
    }
}
