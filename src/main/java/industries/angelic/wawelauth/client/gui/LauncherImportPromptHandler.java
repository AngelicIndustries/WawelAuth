package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiScreen;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.wawelclient.LauncherAccountImport;
import industries.angelic.wawelauth.wawelclient.LauncherAccountImport.Candidate;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;

/**
 * Opens the first-time launcher import prompt once the main menu is showing
 * and a launcher session has been detected. Fires at most once per session.
 */
@SideOnly(Side.CLIENT)
public final class LauncherImportPromptHandler {

    private boolean prompted;

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || prompted) {
            return;
        }

        Minecraft mc = Minecraft.getMinecraft();
        if (!(mc.currentScreen instanceof GuiMainMenu)) {
            return;
        }

        LauncherAccountImport accountImport = LauncherAccountImport.instance();
        if (accountImport == null) {
            return;
        }
        Candidate candidate = accountImport.getPendingImport();
        if (candidate == null) {
            return;
        }

        prompted = true;
        if (AccountNavigator.standalone()) {
            mc.displayGuiScreen(launcher(mc.currentScreen, accountImport, candidate));
        } else {
            LauncherImportPromptScreen.open(candidate);
        }
    }

    private static GuiScreen launcher(GuiScreen parent, LauncherAccountImport service, Candidate candidate) {
        String prefix = "wawelauth.gui.launcher_import.";
        ClientProvider provider = WawelClient.instance()
            .resolveProviderByName(candidate.getProviderName());
        return new StandaloneConfirmScreen(
            parent,
            GuiText.tr(prefix + "title"),
            GuiText.tr(prefix + "detail", candidate.getUsername(), candidate.getProviderName()),
            GuiText.tr(prefix + "question"),
            (x, y) -> AccountFace.draw(candidate.getUsername(), candidate.getProfileUuid(), provider, x, y, 18, 18, 1f),
            prefix + "not_now",
            prefix + "import",
            prefix + "dont_ask",
            choice -> {
                if (service != LauncherAccountImport.instance() || service.getPendingImport() != candidate) return;
                if (choice == 1) service.confirmImport();
                else if (choice == 2) service.suppressImport();
                else service.declineImport();
            });
    }

}
