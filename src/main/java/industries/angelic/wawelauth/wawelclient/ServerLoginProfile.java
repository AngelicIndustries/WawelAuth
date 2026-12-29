package industries.angelic.wawelauth.wawelclient;

import net.minecraft.util.Session;

import industries.angelic.wawelauth.client.picker.AccountChoice;
import industries.angelic.wawelauth.client.picker.ServerSignIns;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;

/** The picker uses the bound profile. In play, use the one actually activated for this connection. */
public final class ServerLoginProfile {

    public final String key;
    public final String name;

    private ServerLoginProfile(long account, String uuid, String name) {
        this.name = name;
        this.key = ServerSignIns.profile(account, uuid, name);
    }

    public static ServerLoginProfile selected(IServerDataExt entry) {
        WawelClient client = WawelClient.instance();
        if (client == null) return null;
        SessionBridge bridge = client.getSessionBridge();
        AccountChoice choice = bridge.chooseAccount(entry.getWawelAccountId(), entry.getWawelCapabilities());
        if (choice.source == AccountChoice.Source.ASK) return null;
        return choice.accountId < 0 ? launcher(bridge)
            : account(
                client.getAccountManager()
                    .getAccount(choice.accountId));
    }

    public static ServerSignIns.Mode mode(IServerDataExt entry) {
        ServerLoginProfile profile = active();
        if (profile == null || profile.key == null) return ServerSignIns.Mode.OFF;
        return entry.getWawelSignIns()
            .mode(profile.key, entry.getWawelServerLogin());
    }

    public static ServerLoginProfile active() {
        WawelClient client = WawelClient.instance();
        if (client == null) return null;
        SessionBridge bridge = client.getSessionBridge();
        ClientAccount active = bridge.getActiveAccount();
        return active == null ? launcher(bridge) : account(active);
    }

    private static ServerLoginProfile launcher(SessionBridge bridge) {
        Session session = bridge.originalSession();
        return session == null ? null : new ServerLoginProfile(-1, session.getPlayerID(), session.getUsername());
    }

    private static ServerLoginProfile account(ClientAccount account) {
        return account == null || account.getProfileUuid() == null ? null
            : new ServerLoginProfile(
                account.getId(),
                account.getProfileUuid()
                    .toString(),
                account.getProfileName());
    }
}
