package industries.angelic.wawelauth.mixins.early.minecraft;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardSaveData;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import industries.angelic.wawelauth.compat.scoreboard.PlayerScoreboard;
import industries.angelic.wawelauth.core.ServerPatchPlan;

@Mixin(ScoreboardSaveData.class)
public abstract class MixinScoreboardSaveData implements ServerPatchPlan.TeamSave {

    @Shadow
    private Scoreboard theScoreboard;

    @Inject(method = "readFromNBT", at = @At("RETURN"), require = 1)
    private void wawelauth$readBoard(NBTTagCompound root, CallbackInfo ci) {
        // Vanilla defers the first read until the scoreboard is attached.
        if (theScoreboard instanceof PlayerScoreboard board) {
            board.wawelauth$memberships()
                .read(theScoreboard, root);
            board.wawelauth$scores()
                .read(theScoreboard, root);
        }
    }

    @Inject(method = "writeToNBT", at = @At("RETURN"), require = 1)
    private void wawelauth$writeBoard(NBTTagCompound root, CallbackInfo ci) {
        if (theScoreboard instanceof PlayerScoreboard board) {
            board.wawelauth$memberships()
                .write(theScoreboard, root);
            board.wawelauth$scores()
                .write(theScoreboard, root);
        }
    }
}
