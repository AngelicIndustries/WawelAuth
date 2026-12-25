package industries.angelic.wawelauth.mixins.late.gtnhlib;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.gtnewhorizon.gtnhlib.teams.TeamCommand;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.authlib.GameProfile;

import industries.angelic.wawelauth.wawelserver.FallbackWhitelistLookup;

/** Invites a {@code name@provider}, in the inviter's dimension only, as GTNHLib does for names. */
@Mixin(value = TeamCommand.class, remap = false)
public abstract class MixinTeamCommand {

    @WrapOperation(
        method = "executeInvite",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/World;getPlayerEntityByName(Ljava/lang/String;)Lnet/minecraft/entity/player/EntityPlayer;",
            remap = true))
    private static EntityPlayer wawelauth$findQualifiedPlayer(World world, String name,
        Operation<EntityPlayer> original) {
        if (!FallbackWhitelistLookup.isQualifiedProviderUsername(name)) return original.call(world, name);
        GameProfile profile = FallbackWhitelistLookup.resolveQualifiedProfile(name);
        return profile == null || profile.getId() == null ? null : world.func_152378_a(profile.getId()); // getPlayerEntityByUUID
    }
}
