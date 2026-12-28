package industries.angelic.wawelauth.mixins.late.serverutilities;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import industries.angelic.wawelauth.compat.serverutilities.ServerUtilitiesForgePlayerResolver;
import serverutils.lib.data.ForgePlayer;
import serverutils.lib.data.Universe;

@Mixin(value = Universe.class, remap = false)
public abstract class MixinUniverse {

    @Inject(
        method = "getPlayer(Ljava/lang/CharSequence;)Lserverutils/lib/data/ForgePlayer;",
        at = @At("HEAD"),
        cancellable = true,
        remap = false)
    private void wawelauth$getProviderQualifiedPlayer(CharSequence nameOrId, CallbackInfoReturnable<ForgePlayer> cir) {
        // A miss must stay a miss. SU's substring fallback can select another player's suffixed name.
        cir.setReturnValue(ServerUtilitiesForgePlayerResolver.resolveCommandPlayer((Universe) (Object) this, nameOrId));
    }
}
