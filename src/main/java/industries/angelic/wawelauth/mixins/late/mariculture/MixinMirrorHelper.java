package industries.angelic.wawelauth.mixins.late.mariculture;

import java.io.File;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.storage.ISaveHandler;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;

import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.compat.PlayerStorageKey;

@Pseudo
@Mixin(targets = "mariculture.magic.MirrorHelper", remap = false)
public abstract class MixinMirrorHelper {

    @Unique
    private static String wawelauth$mirrorKey(EntityPlayer player, String name) {
        // Offline mode intentionally shares one PlayerOffline save while caching by name.
        return AccessorJewelryConfig.wawelauth$offline() ? name : PlayerStorageKey.key(player, name);
    }

    @ModifyExpressionValue(
        method = { "getInventoryForPlayer", "getColorsForPlayer", "saveServer" },
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/entity/player/EntityPlayer;getCommandSenderName()Ljava/lang/String;",
            remap = true),
        require = 5,
        allow = 5)
    private static String wawelauth$cacheKey(String name, @Local(argsOnly = true) EntityPlayer player) {
        return wawelauth$mirrorKey(player, name);
    }

    @ModifyExpressionValue(
        method = "getData(Lnet/minecraft/entity/player/EntityPlayer;)Lmariculture/magic/MirrorSavedData;",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/entity/player/EntityPlayer;getCommandSenderName()Ljava/lang/String;",
            remap = true),
        require = 1,
        allow = 1)
    private static String wawelauth$saveKey(String name, @Local(argsOnly = true) EntityPlayer player) {
        String key = wawelauth$mirrorKey(player, name);
        if (!key.equals(name) && name.equals(new File(name).getName())) {
            ISaveHandler saves = player.worldObj.getSaveHandler();
            File legacy = saves.getMapFileFromName("Mariculture-Mirror-" + name);
            if (legacy != null && legacy.isFile()
                && !saves.getMapFileFromName("Mariculture-Mirror-" + key)
                    .exists()) {
                WawelAuth.LOG.warn(
                    "Unclaimed name-only Mariculture mirror {}. File left untouched. Verify the previous owner before migrating to a UUID filename.",
                    legacy);
            }
        }
        return key;
    }
}
