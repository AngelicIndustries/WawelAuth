package industries.angelic.wawelauth.wawelserver;

import com.google.gson.JsonObject;

import industries.angelic.wawelauth.Config;
import industries.angelic.wawelauth.wawelcore.ping.WawelPingPayload;
import industries.angelic.wawelauth.wawelnet.GameNetwork;

/**
 * Registers server-side ping capability advertisement.
 */
public final class WawelPingServerHooks {

    private WawelPingServerHooks() {}

    public static void register() {
        GameNetwork.advertise(WawelPingServerHooks::payload);
    }

    private static JsonObject payload() {
        WawelServer server = WawelServer.instance();
        if (server == null) return null;
        String key = server.getKeyManager() == null ? null
            : server.getKeyManager()
                .getPublicKeyBase64();
        return WawelPingPayload.buildServerPayload(Config.server(), key);
    }
}
