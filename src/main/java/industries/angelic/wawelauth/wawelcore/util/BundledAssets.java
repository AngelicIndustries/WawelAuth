package industries.angelic.wawelauth.wawelcore.util;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

/** Classpath assets used by the web pages and browser sign-in on all game versions. */
public final class BundledAssets {

    public static final String LOGO = "/assets/wawelauth/Logo_Dragon_Outline.png";

    private BundledAssets() {}

    public static byte[] read(String path) throws IOException {
        InputStream stream = BundledAssets.class.getResourceAsStream(path);
        // Legacy packs use the original filename. Modern resource locations require lowercase.
        if (stream == null && LOGO.equals(path)) {
            stream = BundledAssets.class.getResourceAsStream(LOGO.toLowerCase(Locale.ROOT));
        }
        if (stream == null) return null;
        try (InputStream in = stream) {
            return in.readAllBytes();
        }
    }
}
