package industries.angelic.wawelauth.compat;

import java.io.File;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent.LoadFromFile;

import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.wawelserver.WawelServer;

/** For mods with String inventory keys and UUID-compatible filenames. Name-only saves have no owner proof. */
public final class PlayerStorageKey {

    private PlayerStorageKey() {}

    public static String key(EntityPlayer player, String name) {
        if (WawelServer.instance() == null) return name;
        return player.getUniqueID()
            .toString();
    }

    /** Called only on the old players/ fallback after the UUID primary was absent. */
    public static boolean allowLegacyImport(boolean exists, LoadFromFile event, String mod, String suffix) {
        if (WawelServer.instance() == null) return exists;
        String name = event.entityPlayer.getCommandSenderName();
        if (exists
            || (name.equals(new File(name).getName()) && (new File(event.playerDirectory, name + "." + suffix).isFile()
                || new File(event.playerDirectory, name + "." + suffix + "back").isFile()))) {
            WawelAuth.LOG.warn(
                "Unclaimed name-only {} save for {} in {}. Files left untouched. Verify the previous owner before migrating to UUID filenames.",
                mod,
                name,
                exists ? "players" : event.playerDirectory);
        }
        return false;
    }
}
