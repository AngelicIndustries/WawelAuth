package industries.angelic.wawelauth.wawelcore.util;

public final class StringUtil {

    private StringUtil() {}

    public static String trimToNull(String raw) {
        if (raw == null) return null;
        String value = raw.trim();
        return value.isEmpty() ? null : value;
    }
}
