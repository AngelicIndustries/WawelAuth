package industries.angelic.wawelauth.mixins.late.twilightforest;

import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import industries.angelic.wawelauth.wawelserver.WawelServer;

@Pseudo
@Mixin(targets = "twilightforest.TFEventListener", remap = false)
public abstract class MixinTFRespawnEffect {

    // 2.7.47 clears the main inventory on logout. Skip only the charm effect when restoring Baubles alone.
    // Returning from the listener here would leave both recovery maps uncleared.
    @WrapOperation(
        method = "onPlayerRespawn",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/entity/player/InventoryPlayer;getItemStack()Lnet/minecraft/item/ItemStack;",
            ordinal = 0,
            remap = true),
        require = 1,
        allow = 1)
    private ItemStack wawelauth$charm(InventoryPlayer inventory, Operation<ItemStack> original) {
        return inventory == null && WawelServer.instance() != null ? null : original.call(inventory);
    }
}
