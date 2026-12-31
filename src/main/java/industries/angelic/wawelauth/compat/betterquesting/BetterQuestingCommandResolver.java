package industries.angelic.wawelauth.compat.betterquesting;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayerMP;

import com.mojang.authlib.GameProfile;

import betterquesting.api.api.QuestingAPI;
import betterquesting.storage.NameCache;
import industries.angelic.wawelauth.wawelcore.data.ProviderAwareUserListType;
import industries.angelic.wawelauth.wawelcore.util.StringUtil;
import industries.angelic.wawelauth.wawelserver.FallbackWhitelistLookup;
import industries.angelic.wawelauth.wawelserver.ProviderAwareUserListManager;
import industries.angelic.wawelauth.wawelserver.ProviderQualifiedPlayerLookup;
import industries.angelic.wawelauth.wawelserver.ServerNameLookup;

public final class BetterQuestingCommandResolver {

    private static final ProviderAwareUserListType LIST_TYPE = ProviderAwareUserListType.BETTER_QUESTING_PLAYERS;

    private BetterQuestingCommandResolver() {}

    public static UUID resolvePlayerId(ICommandSender sender, String rawInput) {
        String input = StringUtil.trimToNull(rawInput);
        if (input == null) {
            throw new CommandException("wawelauth.commands.name_requires_online", "");
        }

        UUID uuid = parseUuid(input);
        if (uuid != null) {
            return uuid;
        }

        if (input.startsWith("@")) {
            return resolveSelector(sender, input);
        }

        if (FallbackWhitelistLookup.isQualifiedProviderUsername(input)) {
            UUID id = resolveQualifiedPlayerId(input);
            if (id == null) throw new CommandException("wawelauth.commands.qualified_not_found", input);
            return id;
        }

        GameProfile profile = ServerNameLookup.onlineOrAssigned(input);
        if (profile == null) throw new CommandException("wawelauth.commands.name_requires_online", input);
        rememberOnlineProvider(profile);
        return profile.getId();
    }

    public static List<String> completePlayerTargets(String prefix) {
        String safePrefix = prefix == null ? "" : prefix;
        LinkedHashSet<String> candidates = new LinkedHashSet<>();

        addOnlineCandidates(candidates, safePrefix);
        addCachedNameCandidates(candidates, safePrefix);
        addProviderSuffixCandidates(candidates, safePrefix);

        return new ArrayList<>(candidates);
    }

    public static EntityPlayerMP resolveOnlinePartyActionPlayer(String rawInput) {
        String input = StringUtil.trimToNull(rawInput);
        if (input == null) {
            return null;
        }

        // BQ only sends the invite or removal packet when it has the live entity.
        UUID id = parseUuid(input);
        EntityPlayerMP player = id == null ? ProviderQualifiedPlayerLookup.resolveOnlinePlayer(input)
            : ProviderQualifiedPlayerLookup.findOnlinePlayer(id);
        if (player != null) rememberOnlineProvider(player.getGameProfile());
        return player;
    }

    // BQ calls its NameCache only after the online lookup has missed.
    public static UUID resolvePartyActionPlayerId(String rawInput) {
        return offlinePartyTarget(rawInput, null);
    }

    public static UUID resolvePartyMemberActionPlayerId(String rawInput) {
        return offlinePartyTarget(rawInput, name -> NameCache.INSTANCE.getUUID(name));
    }

    private static UUID offlinePartyTarget(String rawInput, Function<String, UUID> legacyMember) {
        String input = StringUtil.trimToNull(rawInput);
        if (input == null) return null;
        UUID uuid = parseUuid(input);
        if (uuid != null) return uuid;
        if (FallbackWhitelistLookup.isQualifiedProviderUsername(input)) return resolveQualifiedPlayerId(input);
        GameProfile target = cachedPlayer(
            input,
            ServerNameLookup.hasDirectory(),
            ServerNameLookup::onlineOrAssigned,
            legacyMember);
        return target == null ? null : target.getId();
    }

    // A cached name may predate a rename or have belonged to several providers.
    static GameProfile cachedPlayer(String name, boolean directory, Function<String, GameProfile> assigned,
        Function<String, UUID> legacy) {
        if (directory) return assigned.apply(name);
        UUID id = legacy == null ? null : legacy.apply(name);
        return id == null ? null : new GameProfile(id, name);
    }

    private static void rememberOnlineProvider(GameProfile profile) {
        if (profile == null || profile.getId() == null) return;
        String providerKey = ProviderAwareUserListManager.resolveOnlineProviderKey(profile.getId());
        ProviderAwareUserListManager.storeProviderBinding(LIST_TYPE, profile, providerKey);
    }

    static void rememberProviderBinding(UUID playerId, String playerName) {
        if (playerId != null) rememberOnlineProvider(new GameProfile(playerId, StringUtil.trimToNull(playerName)));
    }

    private static UUID resolveSelector(ICommandSender sender, String input) {
        try {
            EntityPlayerMP player = CommandBase.getPlayer(sender, input);
            if (player != null) {
                rememberOnlineProvider(player.getGameProfile());
                return QuestingAPI.getQuestingUUID(player);
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static UUID resolveQualifiedPlayerId(String input) {
        GameProfile profile = FallbackWhitelistLookup.resolveQualifiedProfile(input);
        if (profile == null || profile.getId() == null) return null;

        String providerKey = FallbackWhitelistLookup.resolveQualifiedProviderKey(input);
        if (providerKey == null) {
            providerKey = ProviderAwareUserListManager.resolveInferredProviderKey(profile.getId());
        }
        ProviderAwareUserListManager.storeProviderBinding(LIST_TYPE, profile, providerKey);
        return profile.getId();
    }

    private static void addOnlineCandidates(LinkedHashSet<String> candidates, String prefix) {
        net.minecraft.server.MinecraftServer server = net.minecraft.server.MinecraftServer.getServer();
        if (server == null || server.getConfigurationManager() == null) {
            return;
        }

        for (Object value : server.getConfigurationManager().playerEntityList) {
            if (!(value instanceof EntityPlayerMP)) {
                continue;
            }

            EntityPlayerMP player = (EntityPlayerMP) value;
            GameProfile profile = player.getGameProfile();
            if (profile == null || profile.getId() == null || profile.getName() == null) {
                continue;
            }

            if (ServerNameLookup.hasDirectory()) addMatching(candidates, prefix, profile.getName());
            String provider = ProviderAwareUserListManager.resolveOnlineProviderKey(profile.getId());
            addMatching(candidates, prefix, ServerNameLookup.qualifiedName(profile, provider));
        }
    }

    private static void addCachedNameCandidates(LinkedHashSet<String> candidates, String prefix) {
        boolean directory = ServerNameLookup.hasDirectory();
        Map<UUID, String> bindings = ProviderAwareUserListManager.getProviderBindings(LIST_TYPE);
        for (String name : NameCache.INSTANCE.getAllNames()) {
            String playerName = StringUtil.trimToNull(name);
            if (playerName == null) {
                continue;
            }

            GameProfile profile = cachedPlayer(
                playerName,
                directory,
                ServerNameLookup::onlineOrAssigned,
                NameCache.INSTANCE::getUUID);
            if (profile == null) continue;

            if (directory) addMatching(candidates, prefix, profile.getName());
            String providerKey = ProviderAwareUserListManager.resolveProviderKey(LIST_TYPE, profile, bindings, false);
            if (providerKey == null) {
                providerKey = ProviderAwareUserListManager.resolveKnownProviderKey(profile.getId());
                ProviderAwareUserListManager.storeProviderBinding(LIST_TYPE, profile, providerKey);
            }
            if (providerKey != null) {
                addMatching(candidates, prefix, ServerNameLookup.qualifiedName(profile, providerKey));
            }
        }
    }

    private static void addProviderSuffixCandidates(LinkedHashSet<String> candidates, String prefix) {
        int at = prefix.lastIndexOf('@');
        if (at <= 0) {
            return;
        }

        String username = StringUtil.trimToNull(prefix.substring(0, at));
        if (username == null) {
            return;
        }

        for (String providerKey : ProviderAwareUserListManager.knownProviderKeys()) {
            addMatching(candidates, prefix, username + "@" + providerKey);
        }
    }

    private static void addMatching(LinkedHashSet<String> candidates, String prefix, String candidate) {
        if (candidate != null && CommandBase.doesStringStartWith(prefix, candidate)) {
            candidates.add(candidate);
        }
    }

    private static UUID parseUuid(String rawInput) {
        try {
            return UUID.fromString(rawInput);
        } catch (Exception ignored) {
            return null;
        }
    }
}
