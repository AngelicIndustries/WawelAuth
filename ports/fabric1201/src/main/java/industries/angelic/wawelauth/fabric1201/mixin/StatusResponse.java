package industries.angelic.wawelauth.fabric1201.mixin;

import industries.angelic.wawelauth.fabric1201.MarkedStatus;
import industries.angelic.wawelauth.mc1201.ServerRuntime;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.status.ClientboundStatusResponsePacket;
import net.minecraft.network.protocol.status.ServerStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientboundStatusResponsePacket.class)
abstract class StatusResponse implements MarkedStatus {
    @Unique private boolean wawelauth$marked;

    @Override public void wawelauth$mark() { wawelauth$marked = true; }

    @Inject(method = "write", at = @At("HEAD"), cancellable = true)
    private void wawelauth$status(FriendlyByteBuf output, CallbackInfo ci) {
        if (!wawelauth$marked) return;
        var directory = ServerRuntime.directory();
        if (directory == null) return;
        var status = ((ClientboundStatusResponsePacket) (Object) this).status();
        // Mods such as No Chat Reports add fields in the buffer writer, after the codec runs.
        var encoded = new FriendlyByteBuf(output.alloc().buffer());
        try {
            encoded.writeJsonWithCodec(ServerStatus.CODEC, status);
            output.writeUtf(directory.status(encoded.readUtf()));
        } finally {
            encoded.release();
        }
        ci.cancel();
    }
}
