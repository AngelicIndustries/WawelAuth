package industries.angelic.wawelauth.mixins.early.minecraft;

import net.minecraft.network.NetworkManager;
import net.minecraft.network.handshake.client.C00Handshake;
import net.minecraft.server.network.NetHandlerHandshakeTCP;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import industries.angelic.wawelauth.wawelserver.ProxyBackend;

@Mixin(NetHandlerHandshakeTCP.class)
public abstract class MixinBackendPeer implements ProxyBackend.PeerGuard {

    @Shadow
    @Final
    private NetworkManager field_147386_b;

    @Inject(method = "processHandshake", at = @At("HEAD"), cancellable = true, require = 1)
    private void wawelauth$checkPeer(C00Handshake packet, CallbackInfo ci) {
        if (!ProxyBackend.accepts(field_147386_b.channel())) {
            field_147386_b.channel()
                .close();
            ci.cancel();
        }
    }
}
