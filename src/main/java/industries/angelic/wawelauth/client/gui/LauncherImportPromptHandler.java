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
        mc.displayGuiScreen(launcher(mc.currentScreen, accountImport, candidate));
    }

    private static GuiScreen launcher(GuiScreen parent, LauncherAccountImport service, Candidate candidate) {
        ClientProvider provider = WawelClient.instance()
            .resolveProviderByName(candidate.getProviderName());
        return new StandaloneConfirmScreen(parent, LauncherImportPrompt.question(candidate, provider), choice -> {
            if (service != LauncherAccountImport.instance() || service.getPendingImport() != candidate) return;
            if (choice == 1) service.confirmImport();
            else if (choice == 2) service.suppressImport();
            else service.declineImport();
        });
    }

}
