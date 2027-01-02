package industries.angelic.wawelauth.fabric1201.mixin;

import industries.angelic.wawelauth.fabric1201.MarkedStatus;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.handshake.ClientIntentionPacket;
import net.minecraft.server.network.ServerHandshakePacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerHandshakePacketListenerImpl.class)
abstract class ProviderDiscovery {
    @Shadow @Final private Connection connection;

    @Inject(method = "handleIntention", at = @At("RETURN"))
    private void wawelauth$mark(ClientIntentionPacket packet, CallbackInfo ci) {
        if (packet.getPort() == 0 && connection.getPacketListener() instanceof MarkedStatus request)
            request.wawelauth$mark();
    }
}
