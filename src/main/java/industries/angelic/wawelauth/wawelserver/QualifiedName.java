package industries.angelic.wawelauth.wawelserver;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.util.StringUtil;

/** Provider-qualified command spelling shared by the legacy and Brigadier adapters. */
public final class QualifiedName {

    public final String username;
    public final String providerName;

    private QualifiedName(String username, String providerName) {
        this.username = username;
        this.providerName = providerName;
    }

    public static QualifiedName parse(String rawInput) {
        String value = StringUtil.trimToNull(rawInput);
        if (value == null) return null;

        int at = value.lastIndexOf('@');
        if (at <= 0 || at >= value.length() - 1) {
            return null;
        }

        String username = StringUtil.trimToNull(value.substring(0, at));
        String provider = StringUtil.trimToNull(value.substring(at + 1));
        if (username == null || provider == null) {
            return null;
        }

        return new QualifiedName(username, provider);
    }

    /** One command spelling per issuer. Ambiguous names cannot be resolved or suggested. */
    public static final class Providers {

        private final Map<String, FallbackServer> servers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        private final boolean local;

        public Providers(Iterable<FallbackServer> providers, boolean local) {
            this.local = local;
            for (FallbackServer server : providers) {
                if (server == null || !server.isEnabled()) continue;
                String name = StringUtil.trimToNull(server.getName());
                if (name == null || name.contains("@")
                    || name.chars()
                        .anyMatch(Character::isWhitespace))
                    continue;
                servers.put(name, isLocalAlias(name) || servers.containsKey(name) ? null : server);
            }
        }

        public boolean ambiguous(String name) {
            return servers.containsKey(name) && servers.get(name) == null;
        }

        public FallbackServer fallback(String name) {
            return servers.get(name);
        }

        public String issuer(String name) {
            if (ambiguous(name)) return null;
            FallbackServer server = fallback(name);
            if (server != null) return server.getSessionServerUrl();
            return local && isLocalAlias(name) ? "local" : null;
        }

        public String label(String issuer) {
            if (issuer == null) return null;
            if ("local".equals(issuer)) return local && !ambiguous("local") ? "local" : null;
            for (Map.Entry<String, FallbackServer> entry : servers.entrySet()) {
                if (entry.getValue() != null && issuer.equals(
                    entry.getValue()
                        .getSessionServerUrl()))
                    return entry.getKey();
            }
            return null;
        }

        public List<String> labels() {
            List<String> labels = new ArrayList<>();
            if (label("local") != null) labels.add("local");
            servers.forEach((name, server) -> { if (server != null) labels.add(name); });
            return labels;
        }
    }

    public static boolean isLocalAlias(String providerName) {
        String normalized = StringUtil.trimToNull(providerName);
        if (normalized == null) return false;
        return "local".equalsIgnoreCase(normalized) || "localauth".equalsIgnoreCase(normalized)
            || "wawelauth".equalsIgnoreCase(normalized)
            || "self".equalsIgnoreCase(normalized);
    }
}
