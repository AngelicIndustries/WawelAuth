package industries.angelic.wawelauth.wawelclient;

import net.minecraft.util.Session;

import com.mojang.authlib.GameProfile;

import io.netty.util.AttributeKey;

/** Apply the login reply only to the player for this connection, including respawns. */
public final class ServerPlayerProfile {

    public static final AttributeKey<GameProfile> KEY = new AttributeKey<>("wawelauth:serverProfile");

    private ServerPlayerProfile() {}

    public static Session playerSession(Session session, GameProfile profile) {
        if (profile == null || !profile.getId()
            .equals(
                session.func_148256_e()
                    .getId())
            || profile.getName()
                .equals(session.getUsername()))
            return session;
        return new Session(profile.getName(), session.getPlayerID(), "", "mojang");
    }
}
