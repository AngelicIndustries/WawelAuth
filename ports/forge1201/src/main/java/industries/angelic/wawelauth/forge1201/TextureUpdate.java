package industries.angelic.wawelauth.forge1201;

import java.util.UUID;

import com.mojang.authlib.properties.Property;
import industries.angelic.wawelauth.forge1201.client.PlayerTextures;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/** Optional play channel. Keep the existing player, tab entry and chat session intact. */
record TextureUpdate(UUID id, String value, String signature) {
    private static final String VERSION = "1";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
        ResourceLocation.fromNamespaceAndPath("wawelauth", "textures"), () -> VERSION,
        NetworkRegistry.acceptMissingOr(VERSION), NetworkRegistry.acceptMissingOr(VERSION));

    static void register() {
        CHANNEL.messageBuilder(TextureUpdate.class, 0, NetworkDirection.PLAY_TO_CLIENT)
            .encoder(TextureUpdate::encode)
            .decoder(buf -> new TextureUpdate(buf.readUUID(), buf.readUtf(16384), buf.readUtf(2048)))
            .consumerMainThread((update, ctx) ->
                PlayerTextures.refresh(ctx.get().getNetworkManager(), update.id, update.property()))
            .add();
    }

    private void encode(FriendlyByteBuf buf) {
        buf.writeUUID(id);
        buf.writeUtf(value, 16384);
        buf.writeUtf(signature, 2048);
    }

    private Property property() {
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
        for (var viewer : players.getPlayers()) {
            if (CHANNEL.isRemotePresent(viewer.connection.connection))
                CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), this);
        }
    }
}
