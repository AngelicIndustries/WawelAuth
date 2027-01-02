package industries.angelic.wawelauth.mc1201;

import java.nio.file.Path;

import industries.angelic.wawelauth.forge1201.client.ClientAccounts;
import industries.angelic.wawelauth.forge1201.client.PlayerTextures;
import io.netty.channel.Channel;
import net.minecraft.network.Connection;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

@Mod("wawelauth")
public final class ServerPlatform {
    private static final String VERSION = "1";
    private static final SimpleChannel TEXTURES = NetworkRegistry.newSimpleChannel(
        ResourceLocation.fromNamespaceAndPath("wawelauth", "textures"), () -> VERSION,
        NetworkRegistry.acceptMissingOr(VERSION), NetworkRegistry.acceptMissingOr(VERSION));

    public ServerPlatform() {
        NetworkRegistry.newSimpleChannel(ServerRuntime.NAMES, () -> VERSION, NetworkRegistry.acceptMissingOr(VERSION),
            NetworkRegistry.acceptMissingOr(VERSION));
        TEXTURES.messageBuilder(TextureUpdate.class, 0, NetworkDirection.PLAY_TO_CLIENT)
            .encoder(TextureUpdate::encode)
            .decoder(buf -> new TextureUpdate(buf.readUUID(), buf.readUtf(16384), buf.readUtf(2048)))
            .consumerMainThread((update, ctx) ->
                PlayerTextures.refresh(ctx.get().getNetworkManager(), update.id(), update.property()))
            .add();
        MinecraftForge.EVENT_BUS.addListener((RegisterCommandsEvent event) ->
            ServerRuntime.register(event.getDispatcher(), event.getCommandSelection()));
        MinecraftForge.EVENT_BUS.addListener((ServerAboutToStartEvent event) ->
            ServerRuntime.starting(event.getServer(), ModList.get().getModContainerById("wawelauth")
                .orElseThrow().getModInfo().getVersion().toString()));
        MinecraftForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> ServerRuntime.stopped());
    }

    static Channel channel(Connection connection) { return connection.channel(); }
    static Path configDir() { return FMLPaths.CONFIGDIR.get(); }
    public static boolean remoteNames() { return FMLEnvironment.dist.isClient() && ClientAccounts.remoteNames(); }

    static boolean assignedNames(Connection connection) {
        var remote = NetworkHooks.getConnectionData(connection);
        return remote != null && VERSION.equals(remote.getChannels().get(ServerRuntime.NAMES));
    }

    static void send(ServerPlayer viewer, TextureUpdate update) {
        if (TEXTURES.isRemotePresent(viewer.connection.connection))
            TEXTURES.send(PacketDistributor.PLAYER.with(() -> viewer), update);
    }

    static void mods(ServerRuntime.Mods result) {
        for (var mod : ModList.get().getMods())
            result.add(mod.getDisplayName(), mod.getVersion().toString(), mod.getOwningFile().getFile().getFileName());
    }
}
