package industries.angelic.wawelauth.mixins.late.infiniteinvo;

import net.minecraft.entity.player.EntityPlayer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import com.llamalad7.mixinextras.sugar.Local;

import industries.angelic.wawelauth.compat.PlayerStorageKey;

@Pseudo
@Mixin(targets = "infiniteinvo.item.ItemUnlockSlot", remap = false)
public abstract class MixinItemUnlockSlot {

    @ModifyArg(
        method = { "func_77659_a", "onItemRightClick" },
        at = @At(
            value = "INVOKE",
            target = "Ljava/util/HashMap;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"),
        index = 0,
        require = 1,
        allow = 1)
    private Object wawelauth$unlockKey(Object key, @Local(argsOnly = true) EntityPlayer player) {
        return PlayerStorageKey.key(player, (String) key);
    }
}
