package industries.angelic.wawelauth.compat.nei;

import java.io.File;

import net.minecraft.entity.player.EntityPlayer;

import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.compat.PlayerStorageKey;
import industries.angelic.wawelauth.wawelserver.WawelServer;

/**
 * NEI constructs PlayerSave with only a name and directory. Pass the owner's key with the directory so the constructor
 * still sees the player's actual name for operator checks, notifications and logging.
 */
public final class NeiSaveDirectory extends File {

    private static final long serialVersionUID = 1L;
    private final String filename;

    private NeiSaveDirectory(File directory, String key) {
        super(directory.getPath());
        filename = key + ".dat";
    }

    public static File forPlayer(File directory, EntityPlayer player) {
        if (WawelServer.instance() == null) return directory;
        String name = player.getCommandSenderName();
        return new NeiSaveDirectory(directory, PlayerStorageKey.key(player, name));
    }

    public String filename(String legacy) {
        if (!new File(this, filename).exists() && legacy.equals(new File(legacy).getName())
            && new File(this, legacy).isFile()) {
            WawelAuth.LOG.warn(
                "Unclaimed name-only NEI save {} in {}. File left untouched. Verify the previous owner before migrating to a UUID filename.",
                legacy,
                this);
        }
        return filename;
    }
}
