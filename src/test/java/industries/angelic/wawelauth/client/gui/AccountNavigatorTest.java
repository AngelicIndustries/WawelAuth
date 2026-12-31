package industries.angelic.wawelauth.client.gui;

import java.net.URL;
import java.net.URLClassLoader;

import org.junit.Assert;
import org.junit.Test;

public class AccountNavigatorTest {

    @Test
    public void vanillaNavigationLinksWithoutModularUi() throws Exception {
        // Load a fresh copy of WA so the test runtime cannot resolve its screen classes for us.
        ClassLoader dependencies = new ClassLoader(getClass().getClassLoader()) {

            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("industries.angelic.wawelauth.") || name.startsWith("com.cleanroommc.modularui.")
                    || name.startsWith("industries.angelic.angellib.")) throw new ClassNotFoundException(name);
                return super.loadClass(name, resolve);
            }
        };
        URL classes = AccountNavigator.class.getProtectionDomain()
            .getCodeSource()
            .getLocation();
        try (URLClassLoader isolated = new URLClassLoader(new URL[] { classes }, dependencies)) {
            Class.forName(AccountNavigator.class.getName(), true, isolated)
                .getDeclaredMethods();
            for (String screen : new String[] { "StandaloneAccountManagerScreen", "StandaloneManagerPreview",
                "PlayerPreviewEntity", "PreviewBackMode", "PreviewRenderContext", "StandaloneTextureScreen",
                "TextureFileDialogs", "DesktopFilePicker", "StandaloneCapeCreator", "StandaloneCapeColorPicker",
                "StandaloneCredentials", "StandaloneProxyScreen", "StandaloneLanScreen", "StandaloneConfirmScreen",
                "VanillaAccountPickerScreen", "VanillaLoginScreen", "VanillaRegistrationScreen",
                "VanillaAddProviderScreen", "VanillaProviderSettingsScreen", "FactorScreen",
                "StandaloneServerDropScreen" }) {
                Class<?> type = Class.forName(
                    AccountNavigator.class.getPackage()
                        .getName() + "." + screen,
                    false,
                    isolated);
                type.getDeclaredMethods();
                type.getDeclaredFields();
                type.getDeclaredConstructors();
            }
            Assert.assertThrows(
                ClassNotFoundException.class,
                () -> isolated.loadClass("com.cleanroommc.modularui.screen.ModularScreen"));
        }
    }
}
