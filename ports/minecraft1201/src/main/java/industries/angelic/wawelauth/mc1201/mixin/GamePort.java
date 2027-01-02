package industries.angelic.wawelauth.mc1201.mixin;

import industries.angelic.wawelauth.mc1201.ServerRuntime;
import io.netty.channel.Channel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only the TCP initializer. Local in-memory channels never carry HTTPS. */
@Mixin(targets = "net.minecraft.server.network.ServerConnectionListener$1")
abstract class GamePort {
    @Inject(method = "initChannel(Lio/netty/channel/Channel;)V", at = @At("TAIL"), require = 1, allow = 1)
    private void wawelauth$install(Channel channel, CallbackInfo ci) {
        var backend = ServerRuntime.backend();
        if (backend != null && !backend.accepts(channel)) {
            channel.close();
            return;
        }
        var directory = ServerRuntime.directory();
        if (directory != null) {
            var server = ServerRuntime.server();
            if (server != null) directory.install(channel, server.getConnection().getConnections());
        }
    }
}
