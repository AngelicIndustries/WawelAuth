package industries.angelic.wawelauth.wawelcore.config;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Portable account policy. Platform settings supply the expressions. */
public final class ClientRestrictions {

    public static String[] defaultCredentials() {
        return new String[] { "^Mojang$", "ely\\.by", "littleskin\\.cn" };
    }

    public static ClientRestrictions defaults() {
        return new ClientRestrictions(null, null, null, defaultCredentials());
    }

    private final List<Pattern> disableSkinUpload;
    private final List<Pattern> disableCapeUpload;
    private final List<Pattern> disableTextureReset;
    private final List<Pattern> disableCredentials;

    public ClientRestrictions(String[] skinUpload, String[] capeUpload, String[] textureReset, String[] credentials) {
        disableSkinUpload = compilePatterns(skinUpload);
        disableCapeUpload = compilePatterns(capeUpload);
        disableTextureReset = compilePatterns(textureReset);
        disableCredentials = compilePatterns(credentials);
    }

    public boolean isSkinUploadDisabled(String name, String root) {
        return matchesAny(name, root, disableSkinUpload);
    }

    public boolean isCapeUploadDisabled(String name, String root) {
        return matchesAny(name, root, disableCapeUpload);
    }

    public boolean isTextureResetDisabled(String name, String root) {
        return matchesAny(name, root, disableTextureReset);
    }

    public boolean isCredentialsDisabled(String name, String root) {
        return matchesAny(name, root, disableCredentials);
    }

    private static boolean matchesAny(String providerName, String apiRoot, List<Pattern> patterns) {
        if (patterns.isEmpty()) return false;
        for (Pattern p : patterns) {
            if (providerName != null && p.matcher(providerName)
                .find()) {
                return true;
            }
            if (apiRoot != null && !apiRoot.isEmpty()
                && p.matcher(apiRoot)
                    .find()) {
                return true;
            }
        }
        return false;
    }

    private static List<Pattern> compilePatterns(String[] raw) {
        List<Pattern> result = new ArrayList<>();
        if (raw == null) return result;
        for (String s : raw) {
            if (s != null && !s.trim()
                .isEmpty()) {
                result.add(Pattern.compile(s, Pattern.CASE_INSENSITIVE));
            }
        }
        return result;
    }

}
