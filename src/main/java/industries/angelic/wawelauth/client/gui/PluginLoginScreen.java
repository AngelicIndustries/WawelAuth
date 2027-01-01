package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.client.gui.GuiDisconnected;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.util.Session;

import industries.angelic.wawelauth.client.auth.PluginAction;
import industries.angelic.wawelauth.client.auth.PluginPrompts;

/** Binds the shared plugin prompt to one legacy player and play connection. */
public final class PluginLoginScreen extends LegacyFormScreen implements PluginLoginPopup.Surface {

    private final ServerData server;
    private final String address;
    private EntityClientPlayerMP player;
    private NetHandlerPlayClient handler;
    private final Session session;
    private final boolean automatic;
    private final PluginPrompts prompts;
    private final PluginAction initial;
    private PluginLoginPopup popup;
    private GuiDisconnected disconnect;
    private PluginLoginControls controls;
    private RegistrationReconnect registration;

    PluginLoginScreen(Minecraft mc, PluginPrompts prompts, PluginAction action, boolean automatic) {
        this.prompts = prompts;
        initial = action;
        this.automatic = automatic;
        server = mc.func_147104_D();
        address = server.serverIP;
        player = mc.thePlayer;
        handler = mc.getNetHandler();
        session = mc.getSession();
    }

    @Override
    protected PluginLoginPopup form() {
        String subject = GuiText.tr("wawelauth.gui.plugin_login.destination", session.getUsername(), address);
        return popup = new PluginLoginPopup(
            this,
            subject,
            prompts,
            initial,
            automatic,
            () -> { if (mc.currentScreen == this) mc.displayGuiScreen(disconnect); });
    }

    @Override
    protected int buttonId(int index) {
        // Keep legacy tab, cancel and submit IDs stable when the tabs disappear.
        int remaining = popup.controls.size() - index;
        return remaining > 2 ? index : remaining == 2 ? 11 : 10;
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    // Forge keeps this screen open after unloading the world. Release both world references immediately.
    boolean detach(PluginLoginControls controls, GuiDisconnected reason) {
        if (disconnect != null || session != mc.getSession()
            || !address.equals(server.serverIP)
            || popup == null
            || popup.interrupt() == null) return false;
        player = null;
        handler = null;
        disconnect = reason;
        this.controls = controls;
        registration = new RegistrationReconnect(server, session, prompts.plugin());
        return true;
    }

    void restoreRegistration(String password) {
        popup.restoreRegistration(password);
    }

    @Override
    public boolean current() {
        return mc.currentScreen == this
            && (disconnect != null || (mc.thePlayer == player && mc.getNetHandler() == handler
                && mc.getSession() == session
                && mc.func_147104_D() == server
                && address.equals(server.serverIP)
                && PluginLoginControls.current(mc, prompts)));
    }

    @Override
    public long now() {
        return Minecraft.getSystemTime();
    }

    @Override
    public boolean send(String command) {
        // Leave plugin commands out of local chat history.
        player.sendChatMessage(command);
        return true;
    }

    @Override
    public void reconnect(String password) {
        if (registration == null || !registration.canReconnect(mc)) {
            popup.close();
            return;
        }
        RegistrationReconnect attempt = registration;
        registration = null;
        controls.reconnect(mc, attempt, password);
    }
}
