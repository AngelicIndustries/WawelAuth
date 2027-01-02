package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import industries.angelic.wawelauth.wawelclient.LauncherImportProfile;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;

public final class LauncherImportPrompt {

    private static final String KEY = "wawelauth.gui.launcher_import.";

    private LauncherImportPrompt() {}

    public static ConfirmPopup.Prompt question(LauncherImportProfile profile, ClientProvider provider) {
        return new ConfirmPopup.Prompt(
            tr(KEY + "title"),
            tr(KEY + "detail", profile.getUsername(), ProviderDisplayName.displayName(profile.getProviderName())),
            tr(KEY + "question"),
            new ConfirmPopup.Portrait(profile.getUsername(), profile.getProfileUuid(), provider),
            KEY + "not_now",
            KEY + "import",
            KEY + "dont_ask");
    }

    public static void imported(LauncherImportProfile profile, ClientProvider provider, long id) {
        AccountToast.show(
            () -> tr(KEY + "toast_title", profile.getUsername()),
            () -> tr(KEY + "toast_text"),
            profile.getProfileUuid(),
            profile.getUsername(),
            provider,
            id);
    }
}
