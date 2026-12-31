package industries.angelic.wawelauth.client.gui;

import java.io.File;

import net.minecraft.client.gui.GuiScreen;

import com.cleanroommc.modularui.factory.ClientGUI;

import industries.angelic.angellib.gui.sodiumgui.SodiumGuiTheme;
import industries.angelic.angellib.util.drop.GuiTransitionScheduler;

/** Keep ModularUI screen types out of the JVM's verification of vanilla picker navigation. */
final class ModularAccountScreens {

    private ModularAccountScreens() {}

    static void register() {
        GuiTransitionScheduler.register();
        WawelAuthTooltipStyle.register();
        PopupFrame.setAccent(SodiumGuiTheme::getDefaultAccentColor);
    }

    static void lan(File directory) {
        LanAccessScreen.open(directory);
    }

    static void manager(String provider, long accountId, String proxy) {
        AccountManagerScreen screen = new AccountManagerScreen(provider, accountId);
        screen.initialProviderProxy = proxy;
        ClientGUI.open(screen);
    }

    static void picker(PickerTarget target, String status, PickerTarget.Dialog dialog) {
        ClientGUI.open(new ServerAccountPickerScreen(target, status, dialog));
    }

    static void confirmRemoval(GuiScreen parent, String provider, String title, String subtitle, String hint) {
        ClientGUI.open(new ConfirmRemoveProviderScreen(parent, provider, title, subtitle, hint));
    }
}
