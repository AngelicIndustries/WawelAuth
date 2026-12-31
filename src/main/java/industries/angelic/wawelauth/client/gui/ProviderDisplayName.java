package industries.angelic.wawelauth.client.gui;

import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.platform.ClientPlatform;

public final class ProviderDisplayName {

    private static final String MICROSOFT_DISPLAY_NAME_KEY = "wawelauth.gui.common.microsoft";
    private static final String OFFLINE_DISPLAY_NAME_KEY = "wawelauth.gui.common.offline_account";

    private ProviderDisplayName() {}

    public static boolean isMicrosoftProvider(String providerName) {
        return BuiltinProviders.isMojangProvider(providerName);
    }

    public static boolean isOfflineProvider(String providerName) {
        return BuiltinProviders.isOfflineProvider(providerName);
    }

    public static String displayName(String providerName) {
        if (providerName == null || providerName.trim()
            .isEmpty()) {
            return "?";
        }
        if (isMicrosoftProvider(providerName)) {
            return ClientPlatform.tr(MICROSOFT_DISPLAY_NAME_KEY);
        }
        if (isOfflineProvider(providerName)) {
            return ClientPlatform.tr(OFFLINE_DISPLAY_NAME_KEY);
        }
        return providerName;
    }
}
