package industries.angelic.wawelauth.forge1201.mixin;

import java.net.DatagramSocket;

import net.minecraft.client.server.LanServerPinger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla exits the announcement loop without closing its socket. */
@Mixin(value = LanServerPinger.class, remap = false)
abstract class LanBeacon {
    @Shadow(aliases = "f_120104_") @Final private DatagramSocket socket;

    @Inject(method = "run", at = @At("RETURN"))
    private void wawelauth$close(CallbackInfo ci) {
        socket.close();
    }
}
