package industries.angelic.wawelauth.forge1201;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;

import com.mojang.logging.LogUtils;
import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.session.ProfileHints;
import io.netty.util.AttributeKey;
import net.minecraft.network.Connection;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.network.NetworkRegistry;

@Mod("wawelauth")
public final class WawelForge {
    public static final ResourceLocation NAMES = ResourceLocation.parse(ProfileHints.NAMES);
    public static final AttributeKey<Boolean> PROXY_NAMES = AttributeKey.valueOf("wawelauth:proxy_names");
    private static final String VERSION = "1";
    private static volatile LoginDirectory directory;
    private static volatile VelocityBackend backend;

    public static VelocityBackend backend() {
        return backend;
    }

    public WawelForge() {
        // Forge exchanges the channel versions before admission. The login profile carries the actual name.
        NetworkRegistry.newSimpleChannel(NAMES, () -> VERSION, NetworkRegistry.acceptMissingOr(VERSION),
            NetworkRegistry.acceptMissingOr(VERSION));
        TextureUpdate.register();
        MinecraftForge.EVENT_BUS.addListener(AdminCommands::register);
        MinecraftForge.EVENT_BUS.addListener(QualifiedCommands::register);
        MinecraftForge.EVENT_BUS.addListener(this::starting);
        MinecraftForge.EVENT_BUS.addListener(this::stopped);
    }

    public static boolean assignedNames(Connection connection) {
        if (connection.channel() != null && Boolean.TRUE.equals(connection.channel().attr(PROXY_NAMES).get())) return true;
        var remote = NetworkHooks.getConnectionData(connection);
        return remote != null && VERSION.equals(remote.getChannels().get(NAMES));
    }

    public static LoginDirectory directory() {
        return directory;
    }

    public static void openLan(MinecraftServer server, String ownerSession, List<FallbackServer> providers,
                               boolean offline) throws IOException {
        if (directory != null || server.isDedicatedServer() || !server.usesAuthentication())
            throw new IOException("Cannot start LAN account verification");
        directory = LoginDirectory.lan(server.getWorldPath(LevelResource.ROOT), server.getSingleplayerProfile(),
            ownerSession, providers, offline);
    }

    private void starting(ServerAboutToStartEvent event) {
        MinecraftServer server = event.getServer();
        if (!server.isDedicatedServer()) return;
        Path config = FMLPaths.CONFIGDIR.get().resolve("wawelauth/fallback-servers.json");
        Path world = server.getWorldPath(LevelResource.ROOT);
        try {
            String version = ModList.get().getModContainerById("wawelauth").orElseThrow().getModInfo().getVersion().toString();
            backend = VelocityBackend.open(server, config, world);
            if (backend != null) {
                LogUtils.getLogger().info("Wawel Auth Velocity backend active");
                return;
            }
            var opened = LoginDirectory.open(config, world, server.usesAuthentication(), version, server.getServerDirectory().toPath());
            if (opened != null) opened.attachBoard(server.getScoreboard());
            directory = opened;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot load Wawel Auth server identities", e);
        }
        if (directory != null) LogUtils.getLogger().info("Wawel Auth provider verification active");
    }

    private void stopped(ServerStoppedEvent event) {
        var current = backend;
        backend = null;
        if (current != null) current.close();
        closeDirectory();
    }

    public static void closeDirectory() {
        var current = directory;
        directory = null;
        if (current != null) current.close();
    }
}
