package industries.angelic.wawelauth.wawelserver;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;

import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.wawelcore.data.ProfileProperty;
import industries.angelic.wawelauth.wawelcore.session.SessionProfile;
import industries.angelic.wawelauth.wawelcore.session.SessionVerifier;

/** Authlib boundary shared by dedicated servers and integrated LAN hosts. */
public final class MinecraftProfiles {

    public static final SessionVerifier SESSIONS = new SessionVerifier(WawelAuth::debug);

    private MinecraftProfiles() {}

    public static GameProfile toGameProfile(SessionProfile source) {
        if (source == null) return null;
        GameProfile result = new GameProfile(source.id, source.name);
        for (ProfileProperty property : source.properties) {
            // 1.7.10 S0CPacketSpawnPlayer always writes a signature string.
            if (!property.hasSignature()) continue;
            String key = property.getName();
            result.getProperties()
                .put(key, new Property(key, property.getValue(), property.getSignature()));
        }
        return result;
    }
}
