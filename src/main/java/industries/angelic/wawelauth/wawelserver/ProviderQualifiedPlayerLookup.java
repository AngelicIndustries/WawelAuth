package industries.angelic.wawelauth.wawelserver;

import java.util.UUID;

import net.minecraft.command.PlayerNotFoundException;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.management.ServerConfigurationManager;

import com.mojang.authlib.GameProfile;

import industries.angelic.angellib.util.StringUtil;

public final class ProviderQualifiedPlayerLookup {

    private ProviderQualifiedPlayerLookup() {}

    public static EntityPlayerMP resolveOnlinePlayer(String rawInput) {
        if (FallbackWhitelistLookup.isQualifiedProviderUsername(rawInput)) {
            return findOnlinePlayer(FallbackWhitelistLookup.resolveQualifiedProfile(rawInput));
        }

        return findOnlinePlayerByName(rawInput);
    }

    /**
     * The online player a {@code name@provider} names. Never falls back to the bare name, which may be someone else.
     *
     * @throws PlayerNotFoundException if the provider or player is unknown, or the player is offline
     */
    public static EntityPlayerMP requireQualifiedPlayer(String qualifiedName) {
        EntityPlayerMP player = findOnlinePlayer(FallbackWhitelistLookup.resolveQualifiedProfile(qualifiedName));
        if (player == null) {
            throw new PlayerNotFoundException("wawelauth.commands.online_player_not_found", qualifiedName);
        }
        return player;
    }

    public static EntityPlayerMP findOnlinePlayerByName(String rawInput) {
        String username = StringUtil.trimToNull(rawInput);
        if (username == null) {
            return null;
        }

        MinecraftServer server = MinecraftServer.getServer();
        if (server == null || server.getConfigurationManager() == null) {
            return null;
        }

        return server.getConfigurationManager()
            .func_152612_a(username);
    }

    public static EntityPlayerMP findOnlinePlayer(GameProfile profile) {
        return profile == null ? null : findOnlinePlayer(profile.getId());
    }

    public static EntityPlayerMP findOnlinePlayer(UUID id) {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null || server.getConfigurationManager() == null) {
            return null;
        }

        return findOnlinePlayer(server.getConfigurationManager(), id);
    }

    public static EntityPlayerMP findOnlinePlayer(ServerConfigurationManager manager, UUID id) {
        if (manager == null || id == null) {
            return null;
        }

        for (Object value : manager.playerEntityList) {
            if (!(value instanceof EntityPlayerMP)) {
                continue;
            }

            EntityPlayerMP player = (EntityPlayerMP) value;
            GameProfile profile = player.getGameProfile();
            if (profile != null && id.equals(profile.getId())) {
                return player;
            }
        }

        return null;
    }
}
