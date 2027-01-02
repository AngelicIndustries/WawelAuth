package industries.angelic.wawelauth.client.gui;

import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URLDecoder;

/** A link from WA's public page. Parsing never reads files or contacts the server. */
public final class ServerLink {

    private static final String PREFIX = "wawelauth-server://add?";
    private static final String PATH_PREFIX = "wawelauth-server:/add?name=";
    public final String name, address;

    private ServerLink(String name, String address) {
        this.name = name;
        this.address = address;
    }

    public static ServerLink of(String name, String address) {
        if (!visible(name, 255, true) || !visible(address, 255 + 6, false)) return null;
        return new ServerLink(name, address);
    }

    private static boolean visible(String value, int limit, boolean spaces) {
        if (value == null || value.length() > limit
            || value.trim()
                .isEmpty())
            return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\u00a7' || Character.isISOControl(c)
                || Character.getType(c) == Character.FORMAT
                || (!spaces && (Character.isWhitespace(c) || Character.isSpaceChar(c)))) return false;
        }
        return true;
    }

    public static ServerLink parse(String text) {
        if (text == null || text.length() > 8192) return null;
        text = text.trim();
        if (!text.startsWith(PREFIX)) return null;
        try {
            URI uri = URI.create(text);
            if (uri.getRawFragment() != null) return null;
            String name = null, address = null;
            for (String pair : uri.getRawQuery()
                .split("&")) {
                int eq = pair.indexOf('=');
                if (eq < 0) continue;
                String key = URLDecoder.decode(pair.substring(0, eq), "UTF-8");
                String value = URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                if (key.equals("name") && name == null) name = value;
                else if (key.equals("address") && address == null) address = value;
                else if (key.equals("name") || key.equals("address")) return null;
            }
            return of(name, address);
        } catch (IllegalArgumentException | UnsupportedEncodingException invalid) {
            return null;
        }
    }

    /** X11 GLFW decodes the URI list before Java Path collapses the double slash. Never decode it twice. */
    public static ServerLink fromDropPath(String path) {
        if (!path.startsWith(PATH_PREFIX)) return parse(path);
        int at = path.lastIndexOf("&address=");
        if (at < PATH_PREFIX.length()) return null;
        return of(path.substring(PATH_PREFIX.length(), at), path.substring(at + "&address=".length()));
    }
}
