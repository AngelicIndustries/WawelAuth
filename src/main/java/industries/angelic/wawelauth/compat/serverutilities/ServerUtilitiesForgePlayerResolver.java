package industries.angelic.wawelauth.compat.serverutilities;

import java.util.UUID;

import com.mojang.authlib.GameProfile;

import industries.angelic.wawelauth.wawelcore.data.ProviderAwareUserListType;
import industries.angelic.wawelauth.wawelcore.util.StringUtil;
import industries.angelic.wawelauth.wawelserver.FallbackWhitelistLookup;
import industries.angelic.wawelauth.wawelserver.ProviderAwareUserListManager;
import industries.angelic.wawelauth.wawelserver.ServerNameLookup;
import serverutils.lib.data.ForgePlayer;
import serverutils.lib.data.Universe;
import serverutils.lib.util.ServerUtils;

public final class ServerUtilitiesForgePlayerResolver {

    private static final ProviderAwareUserListType LIST_TYPE = ProviderAwareUserListType.FORGE_PLAYERS;

    private ServerUtilitiesForgePlayerResolver() {}

    public static String serializePlayerKey(ForgePlayer player) {
        if (player == null || player.getId() == null) {
            return "";
        }

        ProviderAwareUserListManager.resolveProviderKey(LIST_TYPE, player.getProfile(), true);
        return player.getId()
            .toString();
    }

    public static ForgePlayer resolveCommandPlayer(Universe universe, CharSequence rawInput) {
        return resolve(universe, rawInput, false);
    }

    public static ForgePlayer resolveStoredPlayer(Universe universe, CharSequence rawInput) {
        return resolve(universe, rawInput, true);
    }

    private static ForgePlayer resolve(Universe universe, CharSequence rawInput, boolean stored) {
        String input = StringUtil.trimToNull(rawInput == null ? null : rawInput.toString());
        if (universe == null || input == null) return null;

        UUID id = serverutils.lib.util.StringUtils.fromString(input);
        if (id != null) {
            return universe.getPlayer(id);
        }

        String fakeName = ServerUtils.FAKE_PLAYER_PROFILE.getName();
        if (fakeName != null && fakeName.equalsIgnoreCase(input)) {
            return universe.getPlayer(ServerUtils.FAKE_PLAYER_PROFILE.getId());
        }

        if (FallbackWhitelistLookup.isQualifiedProviderUsername(input)) {
            return resolveQualifiedPlayer(universe, input);
        }

        // A legacy team may predate the directory. A later assignment cannot establish its owner.
        if (stored) return findStoredPlayerByExactName(universe, input);

        GameProfile profile = ServerNameLookup.onlineOrAssigned(input);
        if (profile == null) return null;
        ForgePlayer player = universe.getPlayer(profile.getId());
        rememberOnlineProvider(player);
        return player;
    }

    private static ForgePlayer resolveQualifiedPlayer(Universe universe, String input) {
        GameProfile profile = FallbackWhitelistLookup.resolveQualifiedProfile(input);
        if (profile == null || profile.getId() == null) {
            return null;
        }

        ForgePlayer player = universe.getPlayer(profile.getId());
        String providerKey = FallbackWhitelistLookup.resolveQualifiedProviderKey(input);
        if (player != null) {
            ProviderAwareUserListManager.storeProviderBinding(LIST_TYPE, player.getProfile(), providerKey);
        }
        return player;
    }

    private static ForgePlayer findStoredPlayerByExactName(Universe universe, String input) {
        ForgePlayer match = null;
        for (ForgePlayer player : universe.getPlayers()) {
            String name = player == null ? null : player.getName();
            if (name != null && name.equalsIgnoreCase(input)) {
                if (match != null) {
                    // Same name under multiple providers, do not guess.
                    return null;
                }
                match = player;
            }
        }

        if (match != null) {
            ProviderAwareUserListManager.resolveProviderKey(LIST_TYPE, match.getProfile(), true);
        }
        return match;
    }

    private static void rememberOnlineProvider(ForgePlayer player) {
        if (player == null || player.getId() == null) {
            return;
        }

        String providerKey = ProviderAwareUserListManager.resolveOnlineProviderKey(player.getId());
        ProviderAwareUserListManager.storeProviderBinding(LIST_TYPE, player.getProfile(), providerKey);
    }
}
