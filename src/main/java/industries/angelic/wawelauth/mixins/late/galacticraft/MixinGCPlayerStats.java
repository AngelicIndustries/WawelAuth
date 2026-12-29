package industries.angelic.wawelauth.mixins.late.galacticraft;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;

import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.compat.GalacticraftSaves;
import industries.angelic.wawelauth.wawelserver.WawelServer;

@Pseudo
@Mixin(targets = "micdoodle8.mods.galacticraft.core.entities.player.GCPlayerStats", remap = false)
public abstract class MixinGCPlayerStats {

    @WrapOperation(
        method = "loadNBTData",
        at = @At(
            value = "INVOKE",
            target = "Lmicdoodle8/mods/galacticraft/core/command/CommandGCInv;getSaveData(Ljava/lang/String;)[Lnet/minecraft/item/ItemStack;"),
        require = 1,
        allow = 1)
    private ItemStack[] wawelauth$pending(String name, Operation<ItemStack[]> original, @Local EntityPlayerMP player,
        @Local(argsOnly = true) NBTTagCompound data) {
        if (WawelServer.instance() == null) return original.call(name);
        ItemStack[] pending = original.call(
            player.getUniqueID()
                .toString());
        // GC replaces the entire inventory on automatic restore, even slots currently occupied by newer gear.
        if (pending != null && GalacticraftSaves.hasEquipment(data)) {
            WawelAuth.LOG.warn(
                "Keeping pending Galacticraft save for {}. Remove current equipment before /gcinv restore.",
                name);
            return null;
        }
        return pending;
    }
}
