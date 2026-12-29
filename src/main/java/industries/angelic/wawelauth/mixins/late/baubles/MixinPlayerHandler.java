package industries.angelic.wawelauth.mixins.late.baubles;

import net.minecraft.entity.player.EntityPlayer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;

import industries.angelic.wawelauth.compat.PlayerStorageKey;

@Pseudo
@Mixin(targets = "baubles.common.lib.PlayerHandler", remap = false)
public abstract class MixinPlayerHandler {

    @ModifyExpressionValue(
        method = { "getPlayerBaubles", "setPlayerBaubles",
            "clearPlayerBaubles(Lnet/minecraft/entity/player/EntityPlayer;)V" },
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/entity/player/EntityPlayer;getCommandSenderName()Ljava/lang/String;",
            remap = true),
        require = 5)
    private static String wawelauth$inventoryKey(String name, @Local(argsOnly = true) EntityPlayer player) {
        return PlayerStorageKey.key(player, name);
    }

    // loadPlayerBaubles inserts directly, bypassing setPlayerBaubles.
    @ModifyArg(
        method = "loadPlayerBaubles",
        at = @At(
            value = "INVOKE",
            target = "Ljava/util/HashMap;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"),
        index = 0,
        require = 1)
    private static Object wawelauth$loadedKey(Object name, @Local(argsOnly = true) EntityPlayer player) {
        return PlayerStorageKey.key(player, (String) name);
    }
}
