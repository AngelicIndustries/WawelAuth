package industries.angelic.wawelauth.forge1201.mixin;

import industries.angelic.wawelauth.mc1201.ServerRuntime;
import net.minecraft.network.protocol.handshake.ClientIntentionPacket;
import net.minecraft.server.network.ServerHandshakePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The handshake listener belongs to one connection. Port zero requests the WA status extension. */
@Mixin(value = ServerHandshakePacketListenerImpl.class, remap = false)
abstract class ProviderDiscovery {
    @Unique private boolean wawelauth$marked;

    @Inject(method = {"handleIntention", "m_7322_"}, at = @At("HEAD"), require = 1, allow = 1)
    private void wawelauth$mark(ClientIntentionPacket packet, CallbackInfo ci) {
        wawelauth$marked = packet.getPort() == 0;
    }

    @ModifyArg(method = {"handleIntention", "m_7322_"}, index = 2, require = 1, allow = 1,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/network/ServerStatusPacketListenerImpl;<init>(Lnet/minecraft/network/protocol/status/ServerStatus;Lnet/minecraft/network/Connection;Ljava/lang/String;)V"))
    private String wawelauth$status(String cached) {
        var directory = ServerRuntime.directory();
        return wawelauth$marked && directory != null ? directory.status(cached) : cached;
    }
}
