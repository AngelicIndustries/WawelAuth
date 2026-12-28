package industries.angelic.wawelauth.mixins.late.openblocks;

import java.util.UUID;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StringUtils;
import net.minecraftforge.common.util.FakePlayer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import industries.angelic.wawelauth.compat.openblocks.GraveOwner;
import industries.angelic.wawelauth.wawelserver.WawelServer;

@Pseudo
@Mixin(targets = "openblocks.common.tileentity.TileEntityGrave", remap = false)
public abstract class MixinTileEntityGrave implements GraveOwner.LegacyGrave {

    @Shadow
    public abstract String getUsername();

    @Unique
    private UUID wawelauth$legacyOwner;

    @Override
    public void wawelauth$recordOwner(UUID id) {
        if (WawelServer.instance() != null && GraveOwner.forTile(this)
            .needsStorage()) wawelauth$legacyOwner = id;
    }

    @Inject(method = "onBlockPlacedBy", at = @At("RETURN"), require = 0)
    private void wawelauth$placed(EntityLivingBase placer, ItemStack stack, CallbackInfo ci) {
        // OpenBlocks treats a custom item name as a decorative inscription.
        if (placer instanceof EntityPlayer player && !(player instanceof FakePlayer) && !stack.hasDisplayName()) {
            wawelauth$recordOwner(player.getUniqueID());
        }
    }

    @Inject(method = { "func_145839_a", "readFromNBT" }, at = @At("RETURN"), require = 1)
    private void wawelauth$loadOwner(NBTTagCompound tag, CallbackInfo ci) {
        if (GraveOwner.forTile(this)
            .needsStorage()) wawelauth$legacyOwner = GraveOwner.read(tag);
    }

    @Inject(method = { "func_145841_b", "writeToNBT" }, at = @At("RETURN"), require = 1)
    private void wawelauth$saveOwner(NBTTagCompound tag, CallbackInfo ci) {
        if (GraveOwner.forTile(this)
            .needsStorage()) GraveOwner.write(tag, wawelauth$legacyOwner);
    }

    @Inject(method = "isOwner", at = @At("HEAD"), cancellable = true, require = 1)
    private void wawelauth$compareOwnerIds(EntityPlayer player, CallbackInfoReturnable<Boolean> cir) {
        UUID owner = GraveOwner.forTile(this)
            .get(this, wawelauth$legacyOwner);
        if (owner != null) {
            cir.setReturnValue(owner.equals(player.getUniqueID()));
        } else if (WawelServer.instance() != null && !StringUtils.isNullOrEmpty(getUsername())) {
            // A historical name cannot identify a provider. Leave genuinely unowned graves to OpenBlocks.
            cir.setReturnValue(false);
        }
    }
}
