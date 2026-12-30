package industries.angelic.wawelauth.mixins.early.minecraft;

import net.minecraft.network.NetworkManager;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import industries.angelic.wawelauth.wawelserver.ProxyBackend;

@Mixin(NetworkManager.class)
public abstract class MixinBackendTick implements ProxyBackend.TickGuard {

    @Inject(method = "processReceivedPackets", at = @At("HEAD"), cancellable = true, require = 1)
    private void wawelauth$waitForApproval(CallbackInfo ci) {
        if (ProxyBackend.waiting((NetworkManager) (Object) this)) ci.cancel();
    }
}
