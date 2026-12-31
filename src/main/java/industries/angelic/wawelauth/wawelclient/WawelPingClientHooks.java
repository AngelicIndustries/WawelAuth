package industries.angelic.wawelauth.wawelclient;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;

import com.google.gson.JsonElement;

import industries.angelic.wawelauth.compat.angellib.AngelLibClient;
import industries.angelic.wawelauth.wawelclient.http.JoinAddressFallback;
import industries.angelic.wawelauth.wawelnet.GameNetwork;

/**
 * Client-side ping deserialization. Capabilities are runtime-only; changes to
 * remembered local-auth identity are persisted on the client thread.
 */
public final class WawelPingClientHooks {

    private static volatile boolean registered;

    private WawelPingClientHooks() {}

    public static synchronized void register() {
        if (registered) return;

        if (GameNetwork.usesAngelLib()) AngelLibClient.register();
        registered = true;
    }

    public static void receive(ServerData serverData, JsonElement wawelElement) {
        if (!(serverData instanceof IServerDataExt)) return;
        long now = System.currentTimeMillis();
        ServerCapabilities capabilities = wawelElement != null && wawelElement.isJsonObject()
            ? ServerCapabilities.fromPayload(wawelElement.getAsJsonObject(), now)
            : ServerCapabilities.unadvertised(now);
        String pingAddress = serverData.serverIP;
        if (capabilities.isLocalAuthSupported()) {
            JoinAddressFallback.register(capabilities.getLocalAuthApiRoot(), pingAddress);
        }
        // Status packets have priority in 1.7.10: this callback runs on Netty, not the UI thread.
        Minecraft.getMinecraft()
            .func_152344_a(() -> {
                if (!java.util.Objects.equals(pingAddress, serverData.serverIP)) return;
                ((IServerDataExt) serverData).setWawelCapabilities(capabilities);
                ServerBindingPersistence.persistLocalAuthMetadata(serverData, capabilities);
            });

    }
}
