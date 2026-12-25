package industries.angelic.wawelauth.mixins.late.gtnhlib;

import java.util.UUID;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnewhorizon.gtnhlib.teams.Team;
import com.gtnewhorizon.gtnhlib.teams.TeamCommandsUtils;
import com.mojang.authlib.GameProfile;

import industries.angelic.wawelauth.wawelserver.FallbackWhitelistLookup;

/** Finds the team member a {@code name@provider} names, online or not. */
@Mixin(value = TeamCommandsUtils.class, remap = false)
public abstract class MixinTeamCommandsUtils {

    @Inject(method = "resolveTeamMemberUuid", at = @At("HEAD"), cancellable = true)
    private static void wawelauth$resolveQualifiedMember(Team team, String name, CallbackInfoReturnable<UUID> cir) {
        if (!FallbackWhitelistLookup.isQualifiedProviderUsername(name)) return;
        GameProfile profile = FallbackWhitelistLookup.resolveQualifiedProfile(name);
        UUID id = profile == null ? null : profile.getId();
        cir.setReturnValue(id != null && team.isMember(id) ? id : null);
    }
}
