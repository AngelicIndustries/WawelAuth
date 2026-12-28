package industries.angelic.wawelauth.mixins.early.minecraft;

import net.minecraft.scoreboard.Score;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.Scoreboard;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import industries.angelic.wawelauth.compat.scoreboard.PlayerScoreboard;
import industries.angelic.wawelauth.core.ServerPatchPlan;

@Mixin(Scoreboard.class)
public abstract class MixinScoreboard implements ServerPatchPlan.ScoreCreation {

    // A lookup can create a zero-valued score without ever calling setScorePoints.
    @Inject(
        method = "func_96529_a",
        at = @At(value = "NEW", target = "net/minecraft/scoreboard/Score"),
        require = 1,
        allow = 1)
    private void wawelauth$createScore(String name, ScoreObjective objective, CallbackInfoReturnable<Score> cir) {
        if (this instanceof PlayerScoreboard board) board.wawelauth$scoreCreated(name);
    }
}
