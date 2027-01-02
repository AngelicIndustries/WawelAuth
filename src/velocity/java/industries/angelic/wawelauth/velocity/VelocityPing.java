package industries.angelic.wawelauth.velocity;

import com.google.gson.JsonObject;
import com.velocitypowered.api.network.ProtocolState;
import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.proxy.InboundConnection;
import com.velocitypowered.proxy.connection.util.VelocityInboundConnection;
import com.velocitypowered.proxy.protocol.packet.StatusResponsePacket;

import industries.angelic.wawelauth.wawelcore.ping.ProviderStatus;
import industries.angelic.wawelauth.wawelcore.ping.WawelPingPayload;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;

/** Velocity's ServerPing has no extension fields. Decorate the final status packet on marked connections only. */
@ChannelHandler.Sharable
final class VelocityPing extends ChannelOutboundHandlerAdapter {

    private final JsonObject providers;

    VelocityPing(VelocitySettings settings) {
        providers = WawelPingPayload.buildServerPayload(settings);
    }

    void attach(InboundConnection connection) {
        // Both supported clients request provider discovery with a zero port.
        if (connection.getProtocolState() != ProtocolState.STATUS
            || (connection.getProtocolVersion() != ProtocolVersion.MINECRAFT_1_7_6
                && connection.getProtocolVersion() != ProtocolVersion.MINECRAFT_1_20)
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
            String status = ProviderStatus.decorate(packet.getStatus(), providers);
            if (!status.equals(packet.getStatus())) message = new StatusResponsePacket(status);
        }
        ctx.write(message, promise);
    }
}
