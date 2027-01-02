package industries.angelic.wawelauth.mc1201;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.logging.LogUtils;
import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.session.ProfileHints;
import io.netty.channel.Channel;
import io.netty.util.AttributeKey;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.Connection;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

public final class ServerRuntime {
    public static final ResourceLocation NAMES = new ResourceLocation(ProfileHints.NAMES);
    public static final AttributeKey<Boolean> PROXY_NAMES = AttributeKey.valueOf("wawelauth:proxy_names");
    private static volatile MinecraftServer currentServer;
    private static volatile LoginDirectory directory;
    private static volatile VelocityBackend backend;

    public static VelocityBackend backend() {
        return backend;
    }

    private ServerRuntime() {}

    interface Mods {
        void add(String name, String version, String filename);
    }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher, Commands.CommandSelection selection) {
        if (selection == Commands.CommandSelection.INTEGRATED) return;
        AdminCommands.register(dispatcher);
        QualifiedCommands.register(dispatcher);
    }

    public static Channel channel(Connection connection) {
        return ServerPlatform.channel(connection);
    }

    public static boolean assignedNames(Connection connection) {
        Channel channel = channel(connection);
        return (channel != null && Boolean.TRUE.equals(channel.attr(PROXY_NAMES).get()))
            || ServerPlatform.assignedNames(connection);
    }

    public static MinecraftServer server() {
        return currentServer;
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

    static void starting(MinecraftServer server, String version) {
        currentServer = server;
        if (!server.isDedicatedServer()) return;
        Path config = ServerPlatform.configDir().resolve("wawelauth/fallback-servers.json");
        Path world = server.getWorldPath(LevelResource.ROOT);
        try {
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

    static void stopped() {
        currentServer = null;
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
