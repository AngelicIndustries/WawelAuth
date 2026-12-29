package industries.angelic.wawelauth.mixins.late.mariculture;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets = "mariculture.core.config.Enchantments$Jewelry", remap = false)
public interface AccessorJewelryConfig {

    @Accessor("JEWELRY_OFFLINE")
    static boolean wawelauth$offline() {
        throw new AssertionError();
    }
}
