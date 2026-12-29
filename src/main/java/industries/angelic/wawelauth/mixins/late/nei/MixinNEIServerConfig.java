package industries.angelic.wawelauth.mixins.late.nei;

import java.io.File;

import net.minecraft.entity.player.EntityPlayer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import com.llamalad7.mixinextras.sugar.Local;

import industries.angelic.wawelauth.compat.PlayerStorageKey;
import industries.angelic.wawelauth.compat.nei.NeiSaveDirectory;
import industries.angelic.wawelauth.wawelserver.ProviderQualifiedPlayerLookup;
import industries.angelic.wawelauth.wawelserver.WawelServer;

@Pseudo
@Mixin(targets = "codechicken.nei.NEIServerConfig", remap = false)
public abstract class MixinNEIServerConfig {

    @ModifyArg(
        method = "loadPlayer",
        at = @At(value = "INVOKE", target = "Lcodechicken/nei/PlayerSave;<init>(Ljava/lang/String;Ljava/io/File;)V"),
        index = 1,
        require = 1,
        allow = 1)
    private static File wawelauth$saveDirectory(File directory, @Local(argsOnly = true) EntityPlayer player) {
        return NeiSaveDirectory.forPlayer(directory, player);
    }

    @ModifyArg(
        method = "loadPlayer",
        at = @At(
            value = "INVOKE",
            target = "Ljava/util/HashMap;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"),
        index = 0,
        require = 1,
        allow = 1)
    private static Object wawelauth$loadKey(Object name, @Local(argsOnly = true) EntityPlayer player) {
        return PlayerStorageKey.key(player, (String) name);
    }

    @ModifyArg(
        method = "unloadPlayer",
        at = @At(value = "INVOKE", target = "Ljava/util/HashMap;remove(Ljava/lang/Object;)Ljava/lang/Object;"),
        index = 0,
        require = 1,
        allow = 1)
    private static Object wawelauth$unloadKey(Object name, @Local(argsOnly = true) EntityPlayer player) {
        return PlayerStorageKey.key(player, (String) name);
    }

    // NEI's API takes the current server name. Only a loaded player has a live inventory.
    @ModifyArg(
        method = "forPlayer",
        at = @At(value = "INVOKE", target = "Ljava/util/HashMap;get(Ljava/lang/Object;)Ljava/lang/Object;"),
        index = 0,
        require = 1,
        allow = 1)
    private static Object wawelauth$onlineKey(Object key) {
        if (WawelServer.instance() == null) return key;
        EntityPlayer player = ProviderQualifiedPlayerLookup.findOnlinePlayerByName((String) key);
        return player == null ? null
            : player.getUniqueID()
                .toString();
    }
}
