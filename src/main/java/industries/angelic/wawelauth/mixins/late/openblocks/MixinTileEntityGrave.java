package industries.angelic.wawelauth.mixins.late.openblocks;

import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import industries.angelic.wawelauth.compat.openblocks.GraveOwner;

/** A grave belongs to the player who died, not to anyone with the same name from another provider. */
@Pseudo
@Mixin(targets = "openblocks.common.tileentity.TileEntityGrave", remap = false)
public abstract class MixinTileEntityGrave {

    @Inject(method = "isOwner", at = @At("HEAD"), cancellable = true)
    private void wawelauth$compareOwnerIds(EntityPlayer player, CallbackInfoReturnable<Boolean> cir) {
        UUID owner = GraveOwner.get(this);
        if (owner != null) cir.setReturnValue(owner.equals(player.getUniqueID()));
    }
}
