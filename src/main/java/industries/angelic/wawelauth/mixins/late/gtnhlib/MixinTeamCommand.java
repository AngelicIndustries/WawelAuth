package industries.angelic.wawelauth.mixins.late.gtnhlib;

import java.util.concurrent.CompletableFuture;

import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnewhorizon.gtnhlib.teams.Team;
import com.gtnewhorizon.gtnhlib.teams.TeamCommand;
import com.gtnewhorizon.gtnhlib.teams.TeamManager;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import industries.angelic.wawelauth.compat.gtnhlib.TeamPlayerSuggestions;
import industries.angelic.wawelauth.wawelserver.FallbackWhitelistLookup;

/**
 * Suggests offline members too, and invites a {@code name@provider}, in the inviter's dimension only, as GTNHLib does
 * for names.
 */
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

    /** The members to promote, demote or kick. GTNHLib suggests only those in the sender's dimension. */
    @Inject(method = "suggestTeamMembers", at = @At("HEAD"), cancellable = true)
    private static void wawelauth$suggestAllMembers(ICommandSender sender, SuggestionsBuilder builder,
        CallbackInfoReturnable<CompletableFuture<Suggestions>> cir) {
        if (!(sender instanceof EntityPlayer player)) return;
        Team team = TeamManager.getTeamByPlayer(player.getUniqueID());
        if (team == null) return;
        TeamPlayerSuggestions.suggestMembers(sender, team, builder);
        cir.setReturnValue(builder.buildFuture());
    }

    /** The first suggestions in the command, those of /gtnhteam invite. */
    @ModifyArg(
        method = "register",
        at = @At(
            value = "INVOKE",
            target = "Lcom/mojang/brigadier/builder/RequiredArgumentBuilder;suggests(Lcom/mojang/brigadier/suggestion/SuggestionProvider;)Lcom/mojang/brigadier/builder/RequiredArgumentBuilder;",
            ordinal = 0))
    private static SuggestionProvider<ICommandSender> wawelauth$suggestProviders(
        SuggestionProvider<ICommandSender> original) {
        return TeamPlayerSuggestions.withProviders(original);
    }
}
