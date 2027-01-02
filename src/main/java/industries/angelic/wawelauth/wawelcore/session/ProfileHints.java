package industries.angelic.wawelauth.wawelcore.session;

import java.util.function.BiConsumer;

import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;

/** Metadata shared by direct and proxied login profiles. Preserve the signed texture exactly as issued. */
public final class ProfileHints {

    public static final String ORIGINAL = "wawelauth:original";
    public static final String ISSUER = "wawelauth:issuer";
    public static final String NAMES = "wawelauth:assigned_names";

    private ProfileHints() {}

    public static void publish(String original, String assigned, String issuer, boolean textures,
        BiConsumer<String, String> add) {
        boolean renamed = !assigned.equals(original);
        if (renamed) add.accept(ORIGINAL, original);
        if (issuer != null && (renamed || textures) && !ProviderEndpoint.MOJANG_SESSION.equals(issuer))
            add.accept(ISSUER, issuer);
    }
}
