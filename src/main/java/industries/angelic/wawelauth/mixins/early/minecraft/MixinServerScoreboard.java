package industries.angelic.wawelauth.mixins.early.minecraft;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.ServerScoreboard;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import industries.angelic.wawelauth.compat.scoreboard.TeamBoard;
import industries.angelic.wawelauth.compat.scoreboard.TeamMemberships;
import industries.angelic.wawelauth.wawelserver.ProviderQualifiedPlayerLookup;
import industries.angelic.wawelauth.wawelserver.WawelServer;

@Mixin(ServerScoreboard.class)
public abstract class MixinServerScoreboard implements TeamBoard {

    @Unique
    private final TeamMemberships wawelauth$teams = new TeamMemberships();

    @Override
    public TeamMemberships wawelauth$memberships() {
        return wawelauth$teams;
    }

    @Inject(method = "func_151392_a", at = @At("RETURN"), require = 1)
    private void wawelauth$assigned(String name, String team, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() || WawelServer.instance() == null) return;
        EntityPlayerMP player = ProviderQualifiedPlayerLookup.findOnlinePlayerByName(name);
        if (player != null && name.equals(player.getCommandSenderName())) {
            wawelauth$teams.assigned(
                name,
                player.getGameProfile()
                    .getId());
        }
    }

    @Inject(method = "removePlayerFromTeam", at = @At("RETURN"), require = 1)
    private void wawelauth$removed(String name, ScorePlayerTeam team, CallbackInfo ci) {
        wawelauth$teams.removed(name);
    }

    // In 1.7.10 broadcastTeamRemoved is actually a metadata update. removeTeam calls func_96513_c.
    @Inject(method = "func_96513_c", at = @At("RETURN"), require = 1)
    private void wawelauth$deleted(ScorePlayerTeam team, CallbackInfo ci) {
        wawelauth$teams.deleted(team);
    }
}
