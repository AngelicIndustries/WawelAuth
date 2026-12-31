// Adapted from AngelLib AccessorNetworkSystem (2157406, LGPL-3.0).
package industries.angelic.wawelauth.mixins.early.network;

import java.util.List;

import net.minecraft.network.NetworkSystem;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(NetworkSystem.class)
public interface AccessorNetworkSystem {

    @Accessor("networkManagers")
    List<?> wawelauth$getNetworkManagers();

}
