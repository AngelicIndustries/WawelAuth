package industries.angelic.wawelauth.mixins.late.dimdoors;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.management.ServerConfigurationManager;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import industries.angelic.wawelauth.wawelserver.FallbackWhitelistLookup;
import industries.angelic.wawelauth.wawelserver.ProviderQualifiedPlayerLookup;

/** {@code name@provider} in /dd-tp. */
@Pseudo
@Mixin(targets = "org.dimdev.dimdoors.commands.CommandTeleportPlayer", remap = false)
public abstract class MixinCommandTeleportPlayer {

    @WrapOperation(
        method = "processCommand",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/management/ServerConfigurationManager;func_152612_a(Ljava/lang/String;)Lnet/minecraft/entity/player/EntityPlayerMP;",
            remap = false)) // ServerConfigurationManager.getPlayerForUsername
    private EntityPlayerMP wawelauth$findQualifiedPlayer(ServerConfigurationManager manager, String name,
        Operation<EntityPlayerMP> original) {
        return FallbackWhitelistLookup.isQualifiedProviderUsername(name)
            ? ProviderQualifiedPlayerLookup.requireQualifiedPlayer(name)
            : original.call(manager, name);
    }
}
