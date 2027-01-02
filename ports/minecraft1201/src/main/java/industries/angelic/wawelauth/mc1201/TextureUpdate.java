package industries.angelic.wawelauth.mc1201;

import java.util.UUID;

import com.mojang.authlib.properties.Property;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;

/** Optional play channel. Keep the existing player, tab entry and chat session intact. */
public record TextureUpdate(UUID id, String value, String signature) {
    void encode(FriendlyByteBuf buf) {
        buf.writeUUID(id);
        buf.writeUtf(value, 16384);
        buf.writeUtf(signature, 2048);
    }

    public static TextureUpdate decode(FriendlyByteBuf buf) {
        return new TextureUpdate(buf.readUUID(), buf.readUtf(16384), buf.readUtf(2048));
    }

    public Property property() {
        return new Property("textures", value, signature);
    }

    void publish(MinecraftServer server, String issuer) {
        var players = server.getPlayerList();
        var owner = players.getPlayer(id);
        if (owner == null || !issuer.equals(ServerProfile.issuer(owner.getGameProfile()))) return;
        // Future joins receive the latest property through vanilla player info.
        var properties = owner.getGameProfile().getProperties();
        properties.removeAll("textures");
        properties.put("textures", property());
        for (var viewer : players.getPlayers()) ServerPlatform.send(viewer, this);
    }
}
