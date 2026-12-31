package industries.angelic.wawelauth.mixins.early.network;

import net.minecraft.network.handshake.client.C00Handshake;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(C00Handshake.class)
public interface AccessorHandshake {

    @Accessor("field_149598_b")
    String wawelauth$getHost();

    @Accessor("field_149599_c")
    int wawelauth$getPort();
}
