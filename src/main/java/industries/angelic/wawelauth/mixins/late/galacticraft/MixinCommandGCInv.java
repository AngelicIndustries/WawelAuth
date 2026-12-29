package industries.angelic.wawelauth.mixins.late.galacticraft;

import net.minecraft.entity.player.EntityPlayerMP;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.mojang.authlib.GameProfile;

import industries.angelic.wawelauth.compat.PlayerStorageKey;
import industries.angelic.wawelauth.wawelserver.ServerNameLookup;
import industries.angelic.wawelauth.wawelserver.WawelServer;

@Pseudo
@Mixin(targets = "micdoodle8.mods.galacticraft.core.command.CommandGCInv", remap = false)
public abstract class MixinCommandGCInv {

    // Only after GC has resolved the target. Its remaining uses of args[1] are save keys and an offline log.
    // Replace this invocation's local array, leaving caller arguments and the player profile unchanged.
    @ModifyExpressionValue(
        method = { "func_71515_b", "processCommand" },
        at = @At(
            value = "INVOKE",
            target = "Lmicdoodle8/mods/galacticraft/core/util/PlayerUtil;getPlayerBaseServerFromPlayerUsername(Ljava/lang/String;Z)Lnet/minecraft/entity/player/EntityPlayerMP;"),
        require = 1,
        allow = 1)
    private EntityPlayerMP wawelauth$target(EntityPlayerMP player, @Local(argsOnly = true) LocalRef<String[]> args) {
        if (WawelServer.instance() == null) return player;
        String action = args.get()[0];
        if (!"restore".equalsIgnoreCase(action) && !"save".equalsIgnoreCase(action)) return player;
        String[] command = args.get()
            .clone();
        GameProfile owner = player == null ? ServerNameLookup.onlineOrAssigned(command[1]) : player.getGameProfile();
        // No assignment means no pending inventory can be released by this offline name.
        command[1] = owner == null ? ""
            : owner.getId()
                .toString();
        args.set(command);
        return player;
    }

    @ModifyExpressionValue(
        method = "doLoad",
        at = @At(value = "INVOKE", target = "Ljava/lang/String;toLowerCase()Ljava/lang/String;"),
        require = 1,
        allow = 1)
    private static String wawelauth$restore(String original, @Local(argsOnly = true) EntityPlayerMP player) {
        return PlayerStorageKey.key(player, original);
    }
}
