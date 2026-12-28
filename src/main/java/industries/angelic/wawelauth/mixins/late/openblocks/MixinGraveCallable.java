package industries.angelic.wawelauth.mixins.late.openblocks;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.authlib.GameProfile;

import industries.angelic.wawelauth.compat.openblocks.GraveOwner;

/** Use the profile captured at death even if the player has disconnected before placement. */
@Pseudo
@Mixin(targets = "openblocks.common.PlayerDeathHandler$GraveCallable", remap = false)
public abstract class MixinGraveCallable {

    @Shadow
    @Final
    private GameProfile stiffId;

    @WrapOperation(
        method = "tryPlaceGrave",
        at = @At(
            value = "INVOKE",
            target = "Lopenblocks/common/tileentity/TileEntityGrave;setUsername(Ljava/lang/String;)V"),
        require = 1,
        allow = 1)
    private void wawelauth$recordDeath(@Coerce Object grave, String name, Operation<Void> original) {
        original.call(grave, name);
        ((GraveOwner.LegacyGrave) grave).wawelauth$recordOwner(stiffId.getId());
    }
}
