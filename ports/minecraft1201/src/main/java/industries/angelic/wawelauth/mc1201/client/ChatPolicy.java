package industries.angelic.wawelauth.mc1201.client;

import net.minecraft.client.Minecraft;
import com.google.gson.JsonObject;
import industries.angelic.wawelauth.compat.authlibinjector.AuthlibInjectorCompat;
import industries.angelic.wawelauth.wawelclient.AccountSelection;
import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.LauncherProvider;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;
import net.minecraft.client.User;

/** Advisory fields from the status ping. Neither is evidence of a particular installed mod or chat key. */
record ChatPolicy(boolean enforcesSecureChat, boolean preventsChatReports) {
    static final ChatPolicy UNKNOWN = new ChatPolicy(false, false);

    enum Notice { NONE, MISSING_KEY, REPORTS_OFF, BOTH }

    // Only Minecraft can supply a chat key. Match the original profile before any server nickname.
    static boolean nativeProfile(AccountSelection account, User launcher) {
        return launcher != null && launcher.getType() == User.Type.MSA
            && BuiltinProviders.isMojangProvider(account.providerName())
            && ProviderEndpoint.MOJANG_SESSION.equals(account.issuer())
            && ProviderEndpoint.MOJANG_AUTH.equals(account.auth())
            && account.profile.equals(launcher.getProfileId()) && account.name.equals(launcher.getName())
            && !AuthlibInjectorCompat.isActive() && LauncherProvider.overrideHost() == null
            && "PROD".equalsIgnoreCase(System.getProperty("minecraft.api.env", "PROD"));
    }

    Notice notice(boolean lacksChatKey) {
        if (lacksChatKey && enforcesSecureChat) return preventsChatReports ? Notice.BOTH : Notice.MISSING_KEY;
        return preventsChatReports ? Notice.REPORTS_OFF : Notice.NONE;
    }

    static ChatPolicy fromStatus(JsonObject status) {
        return new ChatPolicy(advertised(status, "enforcesSecureChat"), advertised(status, "preventsChatReports"));
    }

    private static boolean advertised(JsonObject status, String field) {
        var value = status.get(field);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean() && value.getAsBoolean();
    }
}
