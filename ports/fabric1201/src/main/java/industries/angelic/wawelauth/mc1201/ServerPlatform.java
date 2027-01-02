package industries.angelic.wawelauth.mc1201;

import java.nio.file.Path;

import industries.angelic.wawelauth.mc1201.client.ClientAccounts;
import io.netty.channel.Channel;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerLoginConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerLoginNetworking;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.minecraft.network.Connection;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

public final class ServerPlatform implements ModInitializer {
    public static final ResourceLocation TEXTURES = new ResourceLocation("wawelauth", "textures");

    @Override public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, context, selection) ->
            ServerRuntime.register(dispatcher, selection));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> ServerRuntime.stopped());
        ServerLoginConnectionEvents.QUERY_START.register((handler, server, sender, sync) -> {
            if (ServerRuntime.directory() != null)
                sender.sendPacket(ServerRuntime.NAMES, PacketByteBufs.create().writeVarInt(1));
        });
        ServerLoginNetworking.registerGlobalReceiver(ServerRuntime.NAMES, (server, handler, understood, buf, sync, sender) -> {
            if (understood && buf.readableBytes() == 1 && buf.readByte() == 1)
                handler.connection.channel.attr(ServerRuntime.PROXY_NAMES).set(true);
        });
    }

    public static void starting(net.minecraft.server.MinecraftServer server) {
        String version = FabricLoader.getInstance().getModContainer("wawelauth").orElseThrow()
            .getMetadata().getVersion().getFriendlyString();
        ServerRuntime.starting(server, version);
    }

    static Path configDir() { return FabricLoader.getInstance().getConfigDir(); }
    static Channel channel(Connection connection) { return connection.channel; }
    public static boolean remoteNames() {
        return FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT && ClientAccounts.remoteNames();
    }
    static boolean assignedNames(Connection connection) { return false; }

    static void send(ServerPlayer viewer, TextureUpdate update) {
        if (!ServerPlayNetworking.canSend(viewer, TEXTURES)) return;
        var data = PacketByteBufs.create();
        data.writeVarInt(0); // Forge SimpleChannel message discriminator
        update.encode(data);
        ServerPlayNetworking.send(viewer, TEXTURES, data);
    }

    static void mods(ServerRuntime.Mods result) {
        for (var mod : FabricLoader.getInstance().getAllMods()) {
            var origin = mod.getOrigin();
            if (origin.getKind() != ModOrigin.Kind.PATH || origin.getPaths().size() != 1) continue;
            var path = origin.getPaths().get(0);
            if (!path.getFileName().toString().endsWith(".jar")) continue;
            var info = mod.getMetadata();
            result.add(info.getName(), info.getVersion().getFriendlyString(), path.getFileName().toString());
        }
    }
}
