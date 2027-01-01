package industries.angelic.wawelauth.wawelclient;

import java.io.File;

import net.minecraft.client.Minecraft;

import industries.angelic.wawelauth.wawelclient.data.ClientAccount;

/** Legacy launcher fallback and the default set by versions before 1.0.6. */
public final class LegacyWorldAccounts {

    private LegacyWorldAccounts() {}

    /** Where a world's account comes from. */
    public enum AccountSource {
        /** Chosen for this world. */
        WORLD,
        /** The singleplayer default the world list's Account button chose before 1.0.6, which worlds keep using. */
        DEFAULT,
        /** The account the launcher started the game with. */
        AUTOMATIC
    }

    public static final class WorldAccount {

        public final ClientAccount account;
        public final AccountSource source;

        WorldAccount(ClientAccount account, AccountSource source) {
            this.account = account;
            this.source = source;
        }
    }

    /** The account a world is played with: its own, else the singleplayer default, else the automatic one. */
    public static WorldAccount resolveAccount(File worldDirectory, WawelClient client) {
        if (client == null) return null;
        ClientAccount account = worldDirectory != null
            ? WorldAuthSettings.account(worldDirectory, client.getAccountManager())
            : null;
        if (account != null) return new WorldAccount(account, AccountSource.WORLD);
        return fallbackAccount(worldDirectory, client);
    }

    /** The account a world is played with while it has none of its own; worldDirectory is null for a new world. */
    public static WorldAccount fallbackAccount(File worldDirectory, WawelClient client) {
        if (client == null) return null;
        ClientAccount account = oldDefaultAccount(worldDirectory, client.getAccountManager());
        if (account != null) return new WorldAccount(account, AccountSource.DEFAULT);
        SessionBridge.AutomaticAccount automatic = client.getSessionBridge()
            .peekAccountForUnboundServer(null);
        return automatic != null ? new WorldAccount(automatic.account, AccountSource.AUTOMATIC) : null;
    }

    public static File worldDirectory(String folderName) {
        return new File(new File(Minecraft.getMinecraft().mcDataDir, "saves"), folderName);
    }

    /** The singleplayer default chosen before 1.0.6, unless the world stopped using it. */
    public static ClientAccount oldDefaultAccount(File worldDirectory, AccountManager accountManager) {
        if (worldDirectory != null && Boolean.TRUE.equals(WorldAuthSettings.load(worldDirectory).skipOldDefault)) {
            return null;
        }
        return SingleplayerAccountPersistence.resolveSelectedAccount(accountManager);
    }
}
