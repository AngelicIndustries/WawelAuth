package industries.angelic.wawelauth.forge1201.mixin;

import io.netty.channel.ChannelFuture;
import io.netty.util.concurrent.Future;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A broker lookup can finish after stop() has already closed every channel it could see. */
@Pseudo
@Mixin(targets = "link.e4mc.QuiclimeSession", remap = false)
abstract class E4mcStartup {
    @Unique private volatile boolean wawelauth$stopped;

    @Inject(method = "stop", at = @At("HEAD"), require = 0)
    private void wawelauth$stop(CallbackInfo ci) {
        wawelauth$stopped = true;
    }

    // Match the bind callback by signature. The compiler numbers it differently in e4mc 5 and 6.
    @Inject(method = "name=/^lambda\\$start\\$.*/ desc=/^\\(Llink.*BrokerResponse;Lio.*Future;\\)V$/",
        at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER,
            target = "Llink/e4mc/QuiclimeSession;datagramChannel:Lio/netty/channel/socket/DatagramChannel;"),
        cancellable = true, require = 0)
    private void wawelauth$bound(@Coerce Object broker, Future<?> bound, CallbackInfo ci) {
        if (wawelauth$stopped) {
            ((ChannelFuture) bound).channel().close();
            ci.cancel();
        }
    }
}
