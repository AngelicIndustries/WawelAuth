package industries.angelic.wawelauth.fabric1201.mixin;

import industries.angelic.wawelauth.mc1201.ServerPlatform;
import net.minecraft.server.dedicated.DedicatedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** SERVER_STARTING fires before vanilla applies online-mode and the bind address. */
@Mixin(DedicatedServer.class)
abstract class DedicatedStartup {
    @Inject(method = "initServer", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/network/ServerConnectionListener;startTcpServerListener(Ljava/net/InetAddress;I)V"),
        allow = 1)
    private void wawelauth$starting(CallbackInfoReturnable<Boolean> ci) {
        ServerPlatform.starting((DedicatedServer) (Object) this);
    }
}
