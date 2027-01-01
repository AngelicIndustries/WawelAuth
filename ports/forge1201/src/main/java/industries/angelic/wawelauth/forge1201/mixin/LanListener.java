package industries.angelic.wawelauth.forge1201.mixin;

import java.net.InetSocketAddress;
import java.util.List;

import industries.angelic.wawelauth.forge1201.client.LanControl;
import io.netty.channel.ChannelFuture;
import net.minecraft.server.network.ServerConnectionListener;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** ServerConnectionListener.stop() also closes the local transport and stops ticking the server. */
@Mixin(value = ServerConnectionListener.class, remap = false)
abstract class LanListener implements LanControl.Listener {
    @Shadow(aliases = "f_9703_") @Final private List<ChannelFuture> channels;

    @Override public boolean wawelauth$closePort(int port) {
        for (var future : channels.toArray(ChannelFuture[]::new)) {
            var channel = future.channel();
            if (channel.localAddress() instanceof InetSocketAddress address && address.getPort() == port) {
                if (!channel.close().awaitUninterruptibly().isSuccess()) return false;
                channels.remove(future);
                return true;
            }
        }
        return false;
    }
}
