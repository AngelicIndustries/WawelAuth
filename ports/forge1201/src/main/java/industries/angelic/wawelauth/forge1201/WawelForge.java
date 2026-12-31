package industries.angelic.wawelauth.forge1201;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;

import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;

@Mod("wawelauth")
public final class WawelForge {
    private static volatile LoginDirectory directory;

    public WawelForge() {
        MinecraftForge.EVENT_BUS.addListener(this::starting);
        MinecraftForge.EVENT_BUS.addListener(this::stopped);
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
            directory = LoginDirectory.open(config, world, server.usesAuthentication());
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot load Wawel Auth server identities", e);
        }
        if (directory != null) LogUtils.getLogger().info("Wawel Auth provider verification active");
    }

    private void stopped(ServerStoppedEvent event) {
        directory = null;
    }
}
