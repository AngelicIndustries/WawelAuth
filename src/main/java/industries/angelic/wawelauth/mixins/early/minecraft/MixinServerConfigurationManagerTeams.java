package industries.angelic.wawelauth.mixins.early.minecraft;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.scoreboard.ServerScoreboard;
import net.minecraft.server.management.ServerConfigurationManager;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.mojang.authlib.GameProfile;

import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.compat.scoreboard.PlayerScoreboard;
import industries.angelic.wawelauth.core.ServerPatchPlan;
import industries.angelic.wawelauth.core.ServerPatches;
import industries.angelic.wawelauth.wawelserver.WawelServer;

@Mixin(ServerConfigurationManager.class)
public abstract class MixinServerConfigurationManagerTeams implements ServerPatchPlan.TeamSync {

    // Both Forge and Crucible send this snapshot before adding the new player to the broadcast list.
    @Inject(method = "func_96456_a", at = @At("HEAD"), require = 1)
    private void wawelauth$prepareScoreboard(ServerScoreboard board, EntityPlayerMP player, CallbackInfo ci) {
        if (WawelServer.instance() == null) return;
        ServerPatches.executed(ServerPatchPlan.Hook.TEAM_SYNC);
        GameProfile profile = player.getGameProfile();
        if (profile == null || profile.getId() == null) return;
        String name = player.getCommandSenderName();
        PlayerScoreboard state = (PlayerScoreboard) board;
        if (state.wawelauth$scores()
            .join(board, profile.getId(), name)) {
            WawelAuth.LOG.warn(
                "[Scores] Held unowned scores for {} in WawelAuthScoresV1 in scoreboard.dat. Verify ownership before restoring them.",
                name);
        }
        String legacy = state.wawelauth$memberships()
            .join(board, profile.getId(), name);
        if (legacy != null) {
            WawelAuth.LOG.warn(
                "[Teams] Held unowned membership for {} in {} in scoreboard.dat. Verify the player and reassign the team while they are online.",
                name,
                legacy);
        }
    }
}
