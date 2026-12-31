package industries.angelic.wawelauth.mixins.early.network;

import net.minecraft.network.NetworkManager;
import net.minecraft.network.handshake.client.C00Handshake;
import net.minecraft.server.network.NetHandlerHandshakeTCP;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import industries.angelic.wawelauth.wawelnet.GameNetwork;

@Mixin(NetHandlerHandshakeTCP.class)
public abstract class MixinStatusHandshake {

    @Shadow
    @Final
    private NetworkManager field_147386_b;

    @Inject(method = "processHandshake", at = @At("HEAD"), require = 1)
    private void wawelauth$markStatus(C00Handshake packet, CallbackInfo ci) {
        AccessorHandshake address = (AccessorHandshake) packet;
        // Older AngelLib clients appended a marker to the hostname.
        if (address.wawelauth$getPort() == GameNetwork.STATUS_PORT || address.wawelauth$getHost()
            .contains("\0angellib\0")) {
            field_147386_b.channel()
                .attr(GameNetwork.MARKED)
                .set(true);
        }
    }
}
