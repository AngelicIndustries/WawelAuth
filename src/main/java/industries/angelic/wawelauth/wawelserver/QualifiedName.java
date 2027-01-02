package industries.angelic.wawelauth.wawelserver;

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

    public static boolean isLocalAlias(String providerName) {
        String normalized = StringUtil.trimToNull(providerName);
        if (normalized == null) return false;
        return "local".equalsIgnoreCase(normalized) || "localauth".equalsIgnoreCase(normalized)
            || "wawelauth".equalsIgnoreCase(normalized)
            || "self".equalsIgnoreCase(normalized);
    }
}
