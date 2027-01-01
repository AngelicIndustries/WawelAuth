package industries.angelic.wawelauth.forge1201;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;

import com.mojang.logging.LogUtils;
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
    private static final ResourceLocation NAMES = new ResourceLocation("wawelauth", "assigned_names");
    private static final String VERSION = "1";
    private static volatile LoginDirectory directory;

    public WawelForge() {
        // Forge exchanges the channel versions before admission. The login profile carries the actual name.
        NetworkRegistry.newSimpleChannel(NAMES, () -> VERSION, NetworkRegistry.acceptMissingOr(VERSION),
            NetworkRegistry.acceptMissingOr(VERSION));
        MinecraftForge.EVENT_BUS.addListener(this::starting);
        MinecraftForge.EVENT_BUS.addListener(this::stopped);
    }

    public static boolean assignedNames(Connection connection) {
        var remote = NetworkHooks.getConnectionData(connection);
        return remote != null && VERSION.equals(remote.getChannels().get(NAMES));
    }

    public static LoginDirectory directory() {
        return directory;
    }

    private void starting(ServerAboutToStartEvent event) {
        MinecraftServer server = event.getServer();
        if (!server.isDedicatedServer()) return;
        Path config = FMLPaths.CONFIGDIR.get().resolve("wawelauth/fallback-servers.json");
        Path world = server.getWorldPath(LevelResource.ROOT);
        try {
            String version = ModList.get().getModContainerById("wawelauth").orElseThrow().getModInfo().getVersion().toString();
            directory = LoginDirectory.open(config, world, server.usesAuthentication(), version);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot load Wawel Auth server identities", e);
        }
        if (directory != null) LogUtils.getLogger().info("Wawel Auth provider verification active");
    }

    private void stopped(ServerStoppedEvent event) {
        var current = directory;
        directory = null;
        if (current != null) current.close();
    }
}
