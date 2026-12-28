package industries.angelic.wawelauth.mixins.late.twilightforest;

import net.minecraft.entity.player.EntityPlayer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;

import cpw.mods.fml.common.gameevent.PlayerEvent.PlayerRespawnEvent;
import industries.angelic.wawelauth.compat.PlayerStorageKey;

@Pseudo
@Mixin(targets = "twilightforest.TFEventListener", remap = false)
public abstract class MixinTFEventListener {

    // 2.8.10 also retries pending equipment from livingUpdate via restoreKeptBaubles.
    @WrapOperation(
        method = { "livingDies", "retrieveOrMakeKeepInventory", "onPlayerLogout", "restoreKeptBaubles" },
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/entity/player/EntityPlayer;getCommandSenderName()Ljava/lang/String;",
            remap = true),
        require = 6)
    private String wawelauth$keepingOwner(EntityPlayer player, Operation<String> original) {
        return PlayerStorageKey.key(player, original.call(player));
    }

    // Restrict the replacement to storage. Keep the player's display name in log messages.
    @ModifyArg(
        method = "playerLoadDo",
        at = @At(
            value = "INVOKE",
            target = "Ltwilightforest/TFEventListener;getPlayerFile(Ljava/lang/String;Ljava/io/File;Ljava/lang/String;)Ljava/io/File;"),
        index = 2,
        require = 2)
    private String wawelauth$loadOwner(String name, @Local(argsOnly = true) EntityPlayer player) {
        return PlayerStorageKey.key(player, name);
    }

    @ModifyArg(
        method = "onPlayerRespawn",
        at = @At(value = "INVOKE", target = "Ljava/util/HashMap;containsKey(Ljava/lang/Object;)Z"),
        index = 0,
        require = 2)
    private Object wawelauth$containsKeyOwner(Object name, @Local(argsOnly = true) PlayerRespawnEvent event) {
        return PlayerStorageKey.key(event.player, (String) name);
    }

    @ModifyArg(
        method = "onPlayerRespawn",
        at = @At(value = "INVOKE", target = "Ljava/util/HashMap;get(Ljava/lang/Object;)Ljava/lang/Object;"),
        index = 0,
        require = 1)
    private Object wawelauth$getOwner(Object name, @Local(argsOnly = true) PlayerRespawnEvent event) {
        return PlayerStorageKey.key(event.player, (String) name);
    }

    @ModifyArg(
        method = "onPlayerRespawn",
        at = @At(value = "INVOKE", target = "Ljava/util/HashMap;remove(Ljava/lang/Object;)Ljava/lang/Object;"),
        index = 0,
        require = 1)
    private Object wawelauth$removeOwner(Object name, @Local(argsOnly = true) PlayerRespawnEvent event) {
        return PlayerStorageKey.key(event.player, (String) name);
    }
}
