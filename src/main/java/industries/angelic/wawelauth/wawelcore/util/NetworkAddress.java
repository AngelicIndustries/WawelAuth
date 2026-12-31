package industries.angelic.wawelauth.wawelcore.util;

/** Input and display rules shared by the profile clients and server fallbacks. */
public final class NetworkAddress {

    private NetworkAddress() {}

    public static String normalizeHttpUrl(String raw) {
        String url = StringUtil.trimToNull(raw);
        if (url == null) return null;
        if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://" + url;
        int end = url.length();
        while (end > 0 && url.charAt(end - 1) == '/') end--;
        return url.substring(0, end);
    }

    public static String formatHostPort(String host, int port) {
        if (host == null || host.isEmpty()) return host;
        if (host.indexOf(':') >= 0 && !(host.startsWith("[") && host.endsWith("]"))) host = "[" + host + "]";
        return port > 0 ? host + ":" + port : host;
    }
}
