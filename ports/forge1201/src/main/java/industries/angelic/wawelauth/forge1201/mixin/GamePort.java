package industries.angelic.wawelauth.forge1201.mixin;

import industries.angelic.wawelauth.forge1201.WawelForge;
import io.netty.channel.Channel;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only the TCP initializer. Local in-memory channels never carry HTTPS. */
@Mixin(targets = "net.minecraft.server.network.ServerConnectionListener$1", remap = false)
abstract class GamePort {
    @Inject(method = "initChannel(Lio/netty/channel/Channel;)V", at = @At("TAIL"), require = 1, allow = 1)
    private void wawelauth$install(Channel channel, CallbackInfo ci) {
        var backend = WawelForge.backend();
        if (backend != null && !backend.accepts(channel)) {
            channel.close();
            return;
        }
        var directory = WawelForge.directory();
        if (directory != null) {
            var server = ServerLifecycleHooks.getCurrentServer();
            if (server != null) directory.install(channel, server.getConnection().getConnections());
        }
    }
}
