package industries.angelic.wawelauth.wawelclient;

import java.io.File;

import net.minecraft.client.Minecraft;

/** Legacy save paths and launcher adapters. World selection itself is shared. */
public final class LegacyWorldAccounts {

    private LegacyWorldAccounts() {}

    public static File worldDirectory(String folderName) {
        return new File(new File(Minecraft.getMinecraft().mcDataDir, "saves"), folderName);
    }

    public static WorldAccountResolver.Pick resolve(WorldChoice choice, WawelClient client) {
        SessionBridge bridge = client.getSessionBridge();
        return client.getWorldAccounts()
            .resolve(choice, bridge::launcherProfile, bridge::singleplayerDefault);
    }

    public static WorldAccountResolver.Pick fallback(File directory, WawelClient client) {
        SessionBridge bridge = client.getSessionBridge();
        return client.getWorldAccounts()
            .fallback(directory, bridge::launcherProfile, bridge::singleplayerDefault);
    }
}
