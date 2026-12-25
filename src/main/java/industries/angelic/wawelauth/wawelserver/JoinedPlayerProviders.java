package industries.angelic.wawelauth.wawelserver;

import java.util.Map;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;

import com.mojang.authlib.GameProfile;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent.PlayerLoggedInEvent;
import industries.angelic.wawelauth.wawelcore.data.ProviderAwareUserListType;

/** Remembers which provider each player joined with, so commands can tell offline players with one name apart. */
public final class JoinedPlayerProviders {

    private static boolean registered;

    private JoinedPlayerProviders() {}

    public static synchronized void register() {
        if (registered) return;
        FMLCommonHandler.instance()
            .bus()
            .register(new JoinedPlayerProviders());
        registered = true;
    }

    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerLoggedInEvent event) {
        if (!(event.player instanceof EntityPlayerMP)) return;
        GameProfile profile = event.player.getGameProfile();
        ProviderAwareUserListManager.storeProviderBinding(
            ProviderAwareUserListType.JOINED_PLAYERS,
            profile,
            ProviderAwareUserListManager.resolveInferredProviderKey(profile.getId()));
    }

    /** Everyone's remembered provider. Read once per completion, then passed to {@link #find}. */
    public static Map<UUID, String> all() {
        return ProviderAwareUserListManager.getProviderBindings(ProviderAwareUserListType.JOINED_PLAYERS);
    }

    /** The player's provider, or null if nothing here knows it. */
    public static String find(UUID id, Map<UUID, String> remembered) {
        String provider = remembered.get(id);
        return provider != null ? provider : ProviderAwareUserListManager.resolveKnownProviderKey(id);
    }
}
