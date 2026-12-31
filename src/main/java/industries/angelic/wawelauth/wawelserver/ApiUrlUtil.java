package industries.angelic.wawelauth.wawelserver;

import java.net.InetAddress;

import net.minecraft.server.MinecraftServer;

import industries.angelic.wawelauth.Config;
import industries.angelic.wawelauth.wawelcore.ping.WawelPingPayload;
import industries.angelic.wawelauth.wawelcore.session.SessionVerifier;
import industries.angelic.wawelauth.wawelcore.util.NetworkAddress;

/**
 * URL resolution helpers shared by services that talk to the local or
 * fallback Yggdrasil endpoints.
 */
public final class ApiUrlUtil {

    private ApiUrlUtil() {}

    /**
     * Resolves a configured session server URL to its /session/minecraft base.
     */
    public static String resolveSessionMinecraftBase(String rawSessionServerUrl) {
        return SessionVerifier.minecraftBase(rawSessionServerUrl);
    }

    /**
     * Resolves the local embedded API root: the configured effective API root
     * if present, otherwise loopback on the MC port.
     */
    public static String resolveLocalApiRoot() {
        String configured = ensureHttpScheme(
            WawelPingPayload.normalizeUrl(
                Config.server() == null ? null
                    : Config.server()
                        .getEffectiveApiRoot()));
        if (configured != null) {
            return configured;
        }

        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) return null;

        int port = server.getServerPort();
        if (port <= 0) {
            port = server.getPort();
        }
        if (port <= 0) return null;

        InetAddress loopback = InetAddress.getLoopbackAddress();
        String host = loopback == null ? "127.0.0.1" : loopback.getHostAddress();
        return "http://" + NetworkAddress.formatHostPort(host, port);
    }

    private static String ensureHttpScheme(String value) {
        if (value == null) {
            return null;
        }
        if (value.startsWith("http://") || value.startsWith("https://")) {
            return value;
        }
        return "http://" + value;
    }
}
