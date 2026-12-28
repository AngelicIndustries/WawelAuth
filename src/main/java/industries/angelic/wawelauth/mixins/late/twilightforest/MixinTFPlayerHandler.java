package industries.angelic.wawelauth.mixins.late.twilightforest;

import net.minecraft.entity.player.EntityPlayer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import industries.angelic.wawelauth.compat.PlayerStorageKey;

@Pseudo
@Mixin(targets = "twilightforest.TFPlayerHandler", remap = false)
public abstract class MixinTFPlayerHandler {

    @WrapOperation(
        method = { "clearPlayerMaps", "getPlayerKeepInventory", "setPlayerKeepInventory", "loadPlayerKeepInventory" },
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/entity/player/EntityPlayer;getCommandSenderName()Ljava/lang/String;",
            remap = true),
        require = 4)
    private static String wawelauth$keepingOwner(EntityPlayer player, Operation<String> original) {
        return PlayerStorageKey.key(player, original.call(player));
    }
}
