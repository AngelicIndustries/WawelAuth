package industries.angelic.wawelauth.client.gui;

import java.net.InetSocketAddress;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.multiplayer.ServerAddress;
import net.minecraft.client.multiplayer.ServerData;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.wawelclient.IServerDataExt;
import industries.angelic.wawelauth.wawelclient.ServerBindingPersistence;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;

/** One proxy editor for the account manager and the server picker. */
@SideOnly(Side.CLIENT)
final class StandaloneProxyScreen extends LegacyFormScreen {

    private static final String KEY = ProxyEditorTarget.MANAGER;
    private final ProxyEditorTarget target;
    private final Runnable onClose;
    private final String unavailable;

    static GuiScreen server(ServerData server, Runnable onClose) {
        if (!(server instanceof IServerDataExt))
            return new StandaloneProxyScreen(null, "wawelauth.gui.common.no_server_selected", onClose);
        IServerDataExt ext = (IServerDataExt) server;
        ServerAddress address = ServerAddress.func_78860_a(server.serverIP);
        String host = address == null ? server.serverIP : address.getIP();
        int port = address == null ? 25565 : address.getPort();
        ProxyEditorTarget target = ProxyEditorTarget.server(
            server.serverName,
            host,
            port,
            ext.getWawelServerProxySettings(),
            () -> InetSocketAddress.createUnresolved(host, port),
            settings -> {
                ext.setWawelServerProxySettings(settings);
                if (ServerBindingPersistence.isSavedEntry(server))
                    ServerBindingPersistence.persistServerSelection(server);
            });
        return new StandaloneProxyScreen(target, null, onClose);
    }

    static GuiScreen provider(String name, Runnable onClose) {
        WawelClient client = WawelClient.instance();
        if (client == null || name == null)
            return new StandaloneProxyScreen(null, KEY + "provider_not_available", onClose);
        ClientProvider subject = client.getProviderRegistry()
            .getProvider(name);
        if (subject == null) return new StandaloneProxyScreen(null, KEY + "provider_gone", onClose);
        ProxyEditorTarget target = ProxyEditorTarget.provider(client.getProviderRegistry(), subject);
        return new StandaloneProxyScreen(target, null, onClose);
    }

    private StandaloneProxyScreen(ProxyEditorTarget target, String unavailable, Runnable onClose) {
        this.target = target;
        this.unavailable = unavailable;
        this.onClose = onClose;
    }

    @Override
    protected FormPopup form() {
        return new ProxyPopup(this, target, unavailable, onClose);
    }
}
