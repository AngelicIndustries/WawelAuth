package industries.angelic.wawelauth.compat.angellib;

import industries.angelic.angellib.services.S00PacketServerInfoModifyService;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.wawelclient.WawelPingClientHooks;

public final class AngelLibClient {

    private AngelLibClient() {}

    public static void register() {
        S00PacketServerInfoModifyService.registerDeserializeHandler(
            (response, data, server) -> WawelPingClientHooks
                .receive(server, data == null ? null : data.get(WawelAuth.MODID)));
    }
}
