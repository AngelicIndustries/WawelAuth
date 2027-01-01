package industries.angelic.wawelauth.forge1201.mixin;

import java.util.List;

import industries.angelic.wawelauth.forge1201.client.E4mcRelay;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observe e4mc's decoded control message before it is formatted (or hidden) for chat. */
@Pseudo
@Mixin(targets = "link.e4mc.QuiclimeSession$ControlMessageCodec", remap = false)
abstract class E4mcDomain {
    @Inject(method = "decode", at = @At("RETURN"), require = 0)
    private void wawelauth$assignment(ChannelHandlerContext ctx, ByteBuf in, List<Object> out, CallbackInfo ci) {
        if (!out.isEmpty()) E4mcRelay.assigned(ctx.channel().parent(), out.get(out.size() - 1));
    }
}
