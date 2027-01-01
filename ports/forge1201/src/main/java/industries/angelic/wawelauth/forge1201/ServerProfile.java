package industries.angelic.wawelauth.forge1201;

import java.util.UUID;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;

/** The world owns the play name. The provider owns the UUID, original name and signed properties. */
public final class ServerProfile {
    static final String ORIGINAL = "wawelauth:original";
    static final String ISSUER = "wawelauth:issuer";

    private ServerProfile() {}

    static GameProfile assigned(GameProfile verified, ServerNames.Entry entry, String sessionUrl) {
        var result = new GameProfile(entry.id, entry.name);
        var properties = result.getProperties();
        properties.putAll(verified.getProperties());
        // Only the server's verified result can supply these hints.
        properties.removeAll(ORIGINAL);
        properties.removeAll(ISSUER);
        boolean renamed = !entry.name.equals(entry.original);
        if (renamed) properties.put(ORIGINAL, new Property(ORIGINAL, entry.original));
        if (sessionUrl != null && (renamed || properties.containsKey("textures")) && !ProviderEndpoint.MOJANG_SESSION.equals(sessionUrl)) {
            properties.put(ISSUER, new Property(ISSUER, sessionUrl));
        }
        return result;
    }

    public static String issuer(GameProfile profile) {
        var hints = profile.getProperties().get(ISSUER);
        return hints.size() == 1 ? hints.iterator().next().getValue() : null;
    }

    public static boolean renamed(GameProfile profile) {
        return profile.getProperties().containsKey(ORIGINAL);
    }

    public static String original(GameProfile profile, boolean negotiated) {
        if (!LoginDirectory.validName(profile.getName())) return null;
        var hints = profile.getProperties().get(ORIGINAL);
        if (hints.isEmpty()) return profile.getName();
        if (!negotiated || hints.size() != 1) return null;
        // A returning player keeps the first assignment even if their provider name has since changed.
        String name = hints.iterator().next().getValue();
        return LoginDirectory.validName(name) && !name.equals(profile.getName()) ? name : null;
    }

    public static boolean matches(GameProfile profile, boolean negotiated, UUID id, String name, String provider) {
        return id != null && id.equals(profile.getId()) && name.equals(original(profile, negotiated))
            && (!renamed(profile) || provider == null || provider.equals(issuer(profile))
                || (ProviderEndpoint.MOJANG_SESSION.equals(provider) && !profile.getProperties().containsKey(ISSUER)));
    }
}
