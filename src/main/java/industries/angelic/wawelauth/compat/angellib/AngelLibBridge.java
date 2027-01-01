package industries.angelic.wawelauth.compat.angellib;

import java.util.function.Supplier;

import net.minecraft.network.NetworkManager;
import net.minecraft.network.ServerStatusResponse;

import com.google.gson.JsonObject;

import industries.angelic.angellib.mixininterfaces.INetworkManager;
import industries.angelic.angellib.services.S00PacketServerInfoModifyService;
import industries.angelic.angellib.services.http.HttpPortUnification;
import industries.angelic.angellib.services.http.ReverseProxyHttpHandler;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.wawelcore.config.ServerConfig;
import industries.angelic.wawelauth.wawelnet.HttpRequestHandler;
import industries.angelic.wawelauth.wawelnet.HttpsContextProvider;
import industries.angelic.wawelauth.wawelserver.WawelServer;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.http.FullHttpRequest;

/** Only loaded when AngelLib owns the network hooks. */
public final class AngelLibBridge {

    private AngelLibBridge() {}

    public static void registerPing(Supplier<JsonObject> payload) {
        S00PacketServerInfoModifyService.registerHandler((response, marked) -> {
            JsonObject data = marked ? payload.get() : null;
            return data == null ? null : new S00PacketServerInfoModifyService.KeyValue(WawelAuth.MODID, data);
        });
    }

    public static void decorateBukkitReply(NetworkManager manager, ServerStatusResponse response) {
        if (((INetworkManager) manager).isAngelClient()) S00PacketServerInfoModifyService.modify(response, true);
    }

    public static void installHttp(ServerConfig.Http http) {
        HttpPortUnification.setRequestHandler(
            () -> new HttpRequestHandler(WawelServer.instance()),
            http.getReadTimeoutSeconds(),
            http.getMaxContentLengthBytes());
        if (http.isHttpsEnabled()) {
            HttpPortUnification
                .setHttpsSupport(HttpsContextProvider::newServerEngine, http.getTlsHandshakeTimeoutSeconds());
        }
    }

    public static boolean forward(ChannelHandlerContext ctx, FullHttpRequest request) {
        return ReverseProxyHttpHandler.tryHandle(ctx, request);
    }
}
