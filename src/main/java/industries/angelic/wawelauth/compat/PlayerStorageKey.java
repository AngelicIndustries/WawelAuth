package industries.angelic.wawelauth.compat;

import net.minecraft.entity.player.EntityPlayer;

import industries.angelic.wawelauth.wawelserver.WawelServer;

/** For mods with String inventory keys and UUID-compatible filenames. Name-only saves have no owner proof. */
public final class PlayerStorageKey {

    private PlayerStorageKey() {}

    public static String key(EntityPlayer player, String name) {
        if (WawelServer.instance() == null) return name;
        return player.getUniqueID()
            .toString();
    }
}
