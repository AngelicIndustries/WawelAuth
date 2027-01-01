package industries.angelic.wawelauth.forge1201.mixin;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.Connection;
import net.minecraftforge.network.filters.VanillaConnectionNetworkFilter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Velocity can send another play login on the same channel when leaving Limbo or changing backends. */
@Mixin(value = VanillaConnectionNetworkFilter.class, remap = false)
abstract class ProxyVanillaFilter {
    @Inject(method = "isNecessary", at = @At("HEAD"), cancellable = true)
    private void wawelauth$reuseFilter(Connection connection, CallbackInfoReturnable<Boolean> ci) {
        if (connection.getPacketListener() instanceof ClientPacketListener
            && connection.channel().pipeline().get("forge:vanilla_filter") instanceof VanillaConnectionNetworkFilter) {
            ci.setReturnValue(false);
        }
    }
}
