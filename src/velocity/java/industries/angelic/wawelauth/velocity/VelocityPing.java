package industries.angelic.wawelauth.velocity;

import java.nio.charset.StandardCharsets;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.velocitypowered.api.network.ProtocolState;
import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.proxy.InboundConnection;
import com.velocitypowered.proxy.connection.util.VelocityInboundConnection;
import com.velocitypowered.proxy.protocol.packet.StatusResponsePacket;

import industries.angelic.wawelauth.wawelcore.ping.WawelPingPayload;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;

/** Velocity's ServerPing has no extension fields. Decorate the final status packet on marked connections only. */
@ChannelHandler.Sharable
final class VelocityPing extends ChannelOutboundHandlerAdapter {

    private static final int MAX_STATUS_BYTES = 32767;
    private final JsonObject providers;

    VelocityPing(VelocitySettings settings) {
        providers = WawelPingPayload.buildServerPayload(settings);
    }

    void attach(InboundConnection connection) {
        // AngelLib 1.7.10 sends protocol 5 with a zero port in its status handshake.
        if (connection.getProtocolState() != ProtocolState.STATUS
            || connection.getProtocolVersion() != ProtocolVersion.MINECRAFT_1_7_6
            || connection.getVirtualHost()
                .filter(host -> host.getPort() == 0)
                .isEmpty())
            return;

        // These two internal Velocity types are specific to the distribution pinned by compileVelocity.
        if (connection instanceof VelocityInboundConnection inbound) {
            inbound.getConnection()
                .getChannel()
                .pipeline()
                .addLast(this);
        }
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object message, ChannelPromise promise) {
        if (message instanceof StatusResponsePacket packet) {
            ctx.pipeline()
                .remove(this);
            message = decorate(packet);
        }
        ctx.write(message, promise);
    }

    private StatusResponsePacket decorate(StatusResponsePacket packet) {
        try {
            var status = JsonParser.parseString(packet.getStatus());
            if (!status.isJsonObject()) return packet;
            JsonObject root = status.getAsJsonObject();
            var existing = root.get("angellib");
            if (existing != null && !existing.isJsonObject()) return packet;
            JsonObject angel = existing == null ? new JsonObject() : existing.getAsJsonObject();
            angel.add("wawelauth", providers);
            root.add("angellib", angel);
            String json = root.toString();
            // A large favicon or player sample can leave too little room. Never truncate the issuer list.
            if (json.getBytes(StandardCharsets.UTF_8).length <= MAX_STATUS_BYTES) {
                return new StatusResponsePacket(json);
            }
        } catch (JsonParseException ignored) {
            // Preserve an unexpected response from another plugin.
        }
        return packet;
    }
}
