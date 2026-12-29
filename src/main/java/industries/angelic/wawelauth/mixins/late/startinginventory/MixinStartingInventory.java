package industries.angelic.wawelauth.mixins.late.startinginventory;

import java.io.File;

import net.minecraft.entity.player.EntityPlayer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;

import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.compat.PlayerStorageKey;
import industries.angelic.wawelauth.wawelserver.WawelServer;

@Pseudo
@Mixin(targets = "bspkrs.startinginventory.StartingInventory", remap = false)
public abstract class MixinStartingInventory {

    @ModifyExpressionValue(
        method = "isPlayerNewToWorld",
        at = @At(value = "INVOKE", target = "Lcom/mojang/authlib/GameProfile;getName()Ljava/lang/String;"),
        require = 1,
        allow = 1)
    private static String wawelauth$checkMarker(String name, @Local(argsOnly = true) EntityPlayer player,
        @Local File directory) {
        String key = PlayerStorageKey.key(player, name);
        // The marker contains no owner information. Keep it for manual review without denying another player's kit.
        if (WawelServer.instance() != null && !new File(directory, key + ".si").exists()
            && name.equals(new File(name).getName())
            && new File(directory, name + ".si").isFile()) {
            WawelAuth.LOG.warn(
                "Unclaimed name-only StartingInventory marker for {} in {}. File left untouched. This player will receive the starter kit.",
                name,
                directory);
        }
        return key;
    }

    @ModifyExpressionValue(
        method = "createPlayerFile",
        at = @At(value = "INVOKE", target = "Lcom/mojang/authlib/GameProfile;getName()Ljava/lang/String;"),
        require = 1,
        allow = 1)
    private static String wawelauth$writeMarker(String name, @Local(argsOnly = true) EntityPlayer player) {
        return PlayerStorageKey.key(player, name);
    }
}
