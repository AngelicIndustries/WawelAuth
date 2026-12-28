package industries.angelic.wawelauth.mixins.late.baubles;

import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.management.ServerConfigurationManager;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.authlib.GameProfile;

import industries.angelic.wawelauth.compat.PlayerStorageKey;
import industries.angelic.wawelauth.wawelserver.ProviderQualifiedPlayerLookup;
import industries.angelic.wawelauth.wawelserver.ServerNameLookup;
import industries.angelic.wawelauth.wawelserver.WawelServer;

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

    // The entity overload already supplied a UUID. Direct callers can also pass a server name.
    @ModifyArg(
        method = "clearPlayerBaubles(Ljava/lang/String;Z)V",
        at = @At(value = "INVOKE", target = "Ljava/util/HashMap;remove(Ljava/lang/Object;)Ljava/lang/Object;"),
        index = 0,
        require = 1)
    private static Object wawelauth$clearKey(Object key, @Local(argsOnly = true) boolean client) {
        if (client || WawelServer.instance() == null || !(key instanceof String name) || name.length() > 16) return key;
        GameProfile profile = ServerNameLookup.onlineOrAssigned(name);
        return profile == null ? key
            : profile.getId()
                .toString();
    }

    // When the entity dies or is collected, only its own replacement may inherit the live inventory.
    @WrapOperation(
        method = "baublesPrune",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/management/ServerConfigurationManager;func_152612_a(Ljava/lang/String;)Lnet/minecraft/entity/player/EntityPlayerMP;"),
        require = 1)
    private static EntityPlayerMP wawelauth$replacement(ServerConfigurationManager manager, String key,
        Operation<EntityPlayerMP> original) {
        if (WawelServer.instance() == null) return original.call(manager, key);
        try {
            return ProviderQualifiedPlayerLookup.findOnlinePlayer(manager, UUID.fromString(key));
        } catch (IllegalArgumentException invalidKey) {
            return null;
        }
    }
}
