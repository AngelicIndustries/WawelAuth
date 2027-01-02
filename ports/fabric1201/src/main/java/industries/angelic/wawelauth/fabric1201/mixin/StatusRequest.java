package industries.angelic.wawelauth.fabric1201.mixin;

import industries.angelic.wawelauth.fabric1201.MarkedStatus;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.network.ServerStatusPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(ServerStatusPacketListenerImpl.class)
abstract class StatusRequest implements MarkedStatus {
    @Unique private boolean wawelauth$marked;

    @Override public void wawelauth$mark() { wawelauth$marked = true; }

    @ModifyArg(method = "handleStatusRequest", index = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/network/Connection;send(Lnet/minecraft/network/protocol/Packet;)V"))
    private Packet<?> wawelauth$response(Packet<?> response) {
        if (wawelauth$marked && response instanceof MarkedStatus status) status.wawelauth$mark();
        return response;
    }
}
