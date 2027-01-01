package industries.angelic.wawelauth.wawelserver;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.gui.IUpdatePlayerListBox;
import net.minecraft.server.management.ServerConfigurationManager;

import com.mojang.authlib.GameProfile;

import industries.angelic.wawelauth.Config;
import industries.angelic.wawelauth.Tags;
import industries.angelic.wawelauth.packet.PacketHandler;
import industries.angelic.wawelauth.packet.SkinInvalidatePacket;
import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.data.ProviderAwareUserListType;
import industries.angelic.wawelauth.wawelcore.util.StringUtil;
import industries.angelic.wawelauth.wawelnet.NetException;

final class LegacyAdminHost implements AdminHost {

    private final ConcurrentLinkedQueue<Runnable> mainThreadQueue = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean mainThreadPumpInstalled = new AtomicBoolean(false);

    @Override
    public String version() {
        return Tags.VERSION;
    }

    @Override
    public File configDir() {
        return Config.getConfigDir();
    }

    @Override
    public File serverFile(String name) {
        MinecraftServer server = MinecraftServer.getServer();
        return server == null ? null : server.getFile(name);
    }

    @Override
    public void invalidate(UUID id) {
        PacketHandler.sendToAll(new SkinInvalidatePacket(id));
    }

    @Override
    public boolean onServerThread() {
        return MinecraftServer.getServer() == null || "Server thread".equals(
            Thread.currentThread()
                .getName());
    }

    @Override
    public void schedule(Runnable task) {
        ensureMainThreadPumpInstalled(MinecraftServer.getServer());
        mainThreadQueue.add(task);
    }

    @Override
    public void checkNewUuid(UUID id) {}

    @Override
    public Profile resolve(String username, String key, FallbackServer fallback) {
        GameProfile value = FallbackWhitelistLookup.resolveQualifiedProfile(username + "@" + key);
        return value == null ? null : new Profile(value.getId(), value.getName(), key);
    }

    @Override
    public boolean whitelistEnabled() {
        return requireServerConfigManager().isWhiteListEnabled();
    }

    @Override
    public void whitelistEnabled(boolean enabled) {
        requireServerConfigManager().setWhiteListEnabled(enabled);
    }

    @Override
    public List<Profile> entries(ProviderAwareUserListType type) {
        var scm = requireServerConfigManager();
        List<GameProfile> profiles = type == ProviderAwareUserListType.OPS
            ? ProviderAwareUserListManager.getSavedProfiles(scm.func_152603_m())
            : ProviderAwareUserListManager.getSavedProfiles(scm.func_152599_k());
        List<Profile> rows = new ArrayList<>();
        for (GameProfile p : profiles) {
            if (p != null && p.getId() != null) rows.add(
                new Profile(p.getId(), p.getName(), ProviderAwareUserListManager.resolveProviderKey(type, p, true)));
        }
        return rows;
    }

    @Override
    public void add(ProviderAwareUserListType type, Profile profile) {
        var scm = requireServerConfigManager();
        GameProfile p = new GameProfile(profile.id, profile.name);
        if (type == ProviderAwareUserListType.OPS) scm.func_152605_a(p);
        else scm.func_152601_d(p);
        ProviderAwareUserListManager.storeProviderBinding(type, p, profile.provider);
    }

    @Override
    public void remove(ProviderAwareUserListType type, Profile profile) {
        var scm = requireServerConfigManager();
        GameProfile p = new GameProfile(profile.id, profile.name);
        if (type == ProviderAwareUserListType.OPS) scm.func_152610_b(p);
        else scm.func_152597_c(p);
        ProviderAwareUserListManager.deleteProviderBinding(type, p);
    }

    @Override
    public void transaction(Runnable action) {
        WawelServer server = WawelServer.instance();
        if (server != null) {
            server.runInTransaction(action);
        } else {
            action.run();
        }
    }

    private void ensureMainThreadPumpInstalled(MinecraftServer server) {
        if (!mainThreadPumpInstalled.compareAndSet(false, true)) {
            return;
        }
        server.func_82010_a(/* addTickable */new IUpdatePlayerListBox() {

            @Override
            public void update() {
                Runnable task;
                while ((task = mainThreadQueue.poll()) != null) {
                    task.run();
                }
            }
        });
    }

    @Override
    public int kick(LinkedHashSet<UUID> profileUuids, LinkedHashSet<String> profileNames, String reason) {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) {
            return 0;
        }

        ServerConfigurationManager scm = server.getConfigurationManager();
        if (scm == null) {
            return 0;
        }

        LinkedHashSet<String> normalizedNames = new LinkedHashSet<>();
        for (String profileName : profileNames) {
            String normalized = StringUtil.trimToNull(profileName);
            if (normalized != null) {
                normalizedNames.add(normalized.toLowerCase(Locale.ROOT));
            }
        }

        LinkedHashSet<EntityPlayerMP> toKick = new LinkedHashSet<>();
        for (Object rawPlayer : scm.playerEntityList) {
            if (!(rawPlayer instanceof EntityPlayerMP)) {
                continue;
            }

            EntityPlayerMP player = (EntityPlayerMP) rawPlayer;
            GameProfile gameProfile = player.getGameProfile();
            UUID onlineUuid = gameProfile == null ? null : gameProfile.getId();
            String onlineName = gameProfile == null ? StringUtil.trimToNull(player.getCommandSenderName())
                : StringUtil.trimToNull(gameProfile.getName());
            boolean uuidMatch = onlineUuid != null && profileUuids.contains(onlineUuid);
            boolean nameMatch = onlineName != null && normalizedNames.contains(onlineName.toLowerCase(Locale.ROOT));
            if (uuidMatch || nameMatch) {
                toKick.add(player);
            }
        }

        int kicked = 0;
        for (EntityPlayerMP player : toKick) {
            if (player.playerNetServerHandler == null) {
                continue;
            }
            player.playerNetServerHandler.kickPlayerFromServer(reason);
            kicked++;
        }
        return kicked;
    }

    private ServerConfigurationManager requireServerConfigManager() {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) {
            throw NetException.serviceUnavailable("Minecraft server is not running.");
        }
        ServerConfigurationManager scm = server.getConfigurationManager();
        if (scm == null) {
            throw NetException.serviceUnavailable("Server configuration manager is not available.");
        }
        return scm;
    }

}
