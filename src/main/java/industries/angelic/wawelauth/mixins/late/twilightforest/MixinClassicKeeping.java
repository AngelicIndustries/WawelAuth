package industries.angelic.wawelauth.mixins.late.twilightforest;

import net.minecraft.entity.player.EntityPlayer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;

import industries.angelic.wawelauth.compat.PlayerStorageKey;

@Pseudo
@Mixin(targets = "twilightforest.TFEventListener", remap = false)
public abstract class MixinClassicKeeping {

    @WrapOperation(
        method = { "livingDies", "retrieveOrMakeKeepInventory" },
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/entity/player/EntityPlayer;getCommandSenderName()Ljava/lang/String;",
            remap = true),
        require = 6,
        allow = 6)
    private String wawelauth$keepingOwner(EntityPlayer player, Operation<String> original) {
        return PlayerStorageKey.key(player, original.call(player));
    }

    // The second name read in both callbacks is used for logging. Change only the map arguments.
    @ModifyArg(
        method = { "onPlayerRespawn", "onPlayerLogout" },
        at = @At(value = "INVOKE", target = "Ljava/util/HashMap;containsKey(Ljava/lang/Object;)Z"),
        index = 0,
        require = 2,
        allow = 2)
    private Object wawelauth$containsKeyOwner(Object name, @Local EntityPlayer player) {
        return PlayerStorageKey.key(player, (String) name);
    }

    @ModifyArg(
        method = { "onPlayerRespawn", "onPlayerLogout" },
        at = @At(value = "INVOKE", target = "Ljava/util/HashMap;get(Ljava/lang/Object;)Ljava/lang/Object;"),
        index = 0,
        require = 2,
        allow = 2)
    private Object wawelauth$getOwner(Object name, @Local EntityPlayer player) {
        return PlayerStorageKey.key(player, (String) name);
    }

    @ModifyArg(
        method = { "onPlayerRespawn", "onPlayerLogout" },
        at = @At(value = "INVOKE", target = "Ljava/util/HashMap;remove(Ljava/lang/Object;)Ljava/lang/Object;"),
        index = 0,
        require = 2,
        allow = 2)
    private Object wawelauth$removeOwner(Object name, @Local EntityPlayer player) {
        return PlayerStorageKey.key(player, (String) name);
    }
}
