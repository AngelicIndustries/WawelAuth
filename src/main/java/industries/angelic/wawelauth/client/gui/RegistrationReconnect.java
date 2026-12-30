package industries.angelic.wawelauth.client.gui;

import java.util.Objects;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiDownloadTerrain;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.multiplayer.GuiConnecting;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.util.Session;

import industries.angelic.wawelauth.client.auth.LoginPlugin;
import industries.angelic.wawelauth.client.auth.PluginAction;
import industries.angelic.wawelauth.client.auth.PluginPrompts;
import industries.angelic.wawelauth.client.picker.AccountChoice;
import industries.angelic.wawelauth.wawelclient.IServerDataExt;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;

/** The original destination of a registration. A reconnect can create a new Session for the same account. */
final class RegistrationReconnect {

    private enum Stage {
        START,
        CONNECTING,
        TERRAIN
    }

    private Stage stage = Stage.START;
    private long deadline;
    private String draft;
    private final ServerData server;
    private final String address;
    private final String username;
    private final String profile;
    private final long account;
    private final LoginPlugin plugin;

    RegistrationReconnect(ServerData server, Session session, LoginPlugin plugin) {
        this.server = server;
        address = server.serverIP;
        username = session.getUsername();
        profile = session.getPlayerID();
        account = activeAccount();
        this.plugin = plugin;
    }

    private static long activeAccount() {
        WawelClient client = WawelClient.instance();
        ClientAccount active = client == null ? null
            : client.getSessionBridge()
                .getActiveAccount();
        return active == null ? -1 : active.getId();
    }

    boolean canReconnect(Minecraft mc) {
        WawelClient client = WawelClient.instance();
        if (client == null || !(server instanceof IServerDataExt ext) || !sameIdentity(mc.getSession())) return false;
        AccountChoice next = client.getSessionBridge()
            .chooseAccount(ext.getWawelAccountId(), ext.getWawelCapabilities());
        return next.source != AccountChoice.Source.ASK && account == next.accountId
            && (account < 0 || client.getAccountManager()
                .getAccount(account) != null);
    }

    private boolean sameIdentity(Session session) {
        return address.equals(server.serverIP) && username.equals(session.getUsername())
            && Objects.equals(profile, session.getPlayerID())
            && account == activeAccount();
    }

    ServerData begin(String password) {
        draft = password;
        deadline = Minecraft.getSystemTime() + 30_000;
        return server;
    }

    boolean current(Minecraft mc, long now) {
        return now < deadline && server == mc.func_147104_D() && sameIdentity(mc.getSession());
    }

    // A different screen, another connection or a second world load ends the attempt.
    boolean advance(Minecraft mc, GuiScreen screen) {
        if (!current(mc, Minecraft.getSystemTime())) return false;
        if (stage == Stage.START && screen instanceof GuiConnecting) stage = Stage.CONNECTING;
        else if (stage == Stage.CONNECTING && screen instanceof GuiDownloadTerrain) stage = Stage.TERRAIN;
        else return stage == Stage.TERRAIN && screen == null;
        return true;
    }

    String take(PluginPrompts prompts, PluginAction action) {
        String password = draft;
        draft = null;
        return stage == Stage.TERRAIN && action == PluginAction.REGISTER && prompts.plugin() == plugin ? password
            : null;
    }
}
