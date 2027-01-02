package industries.angelic.wawelauth.wawelcore.config;

import com.gtnewhorizon.gtnhlib.config.Config;

/** Client settings for account management and server connections. */
@Config(modid = "wawelauth", category = "client", configSubDirectory = "wawelauth")
public class ClientConfig {

    @Config.Comment("Regex patterns matched against provider name/API root. Skin upload is disabled for matches, even where the provider offers it. Which providers offer it is detected.")
    @Config.DefaultStringList({})
    public static String[] disableSkinUpload = {};

    @Config.Comment("Regex patterns matched against provider name/API root. Cape upload is disabled for matches, even where the provider offers it. Which providers offer it is detected.")
    @Config.DefaultStringList({})
    public static String[] disableCapeUpload = {};

    @Config.Comment("Regex patterns matched against provider name/API root. Texture reset is disabled for matches, even where the provider offers it. Which providers offer it is detected.")
    @Config.DefaultStringList({})
    public static String[] disableTextureReset = {};

    @Config.Comment("Regex patterns matched against provider name/API root. Credential management is disabled for matches.")
    @Config.DefaultStringList({ "^Mojang$", "ely\\.by", "littleskin\\.cn" })
    public static String[] disableCredentials = ClientRestrictions.defaultCredentials();

    @Config.Comment("Refuse to connect to servers on Mojang's list of blocked servers, as the game does without Wawel Auth.")
    @Config.DefaultBoolean(false)
    public static boolean enforceMojangBlockedServers = false;

    @Config.Ignore
    private static transient ClientRestrictions restrictions;

    public static synchronized ClientRestrictions restrictions() {
        if (restrictions == null) restrictions = new ClientRestrictions(
            disableSkinUpload,
            disableCapeUpload,
            disableTextureReset,
            disableCredentials);
        return restrictions;
    }

    public static synchronized void invalidatePatternCache() {
        restrictions = null;
        industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.configure(ClientConfig::restrictions);
    }

    public static boolean isSkinUploadDisabled(String name, String root) {
        return restrictions().isSkinUploadDisabled(name, root);
    }

    public static boolean isCapeUploadDisabled(String name, String root) {
        return restrictions().isCapeUploadDisabled(name, root);
    }

    public static boolean isTextureResetDisabled(String name, String root) {
        return restrictions().isTextureResetDisabled(name, root);
    }

    public static boolean isCredentialsDisabled(String name, String root) {
        return restrictions().isCredentialsDisabled(name, root);
    }
}
