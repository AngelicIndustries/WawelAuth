package industries.angelic.wawelauth.mc1201.mixin;

import industries.angelic.wawelauth.mc1201.ServerRuntime;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.ScoreboardSaveData;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ScoreboardSaveData.class)
abstract class ScoreboardOwnership {
    @Shadow(aliases = "f_83509_") @Final private Scoreboard scoreboard;

    @Inject(method = {"load", "m_166102_"}, at = @At("HEAD"), allow = 1)
    private void wawelauth$load(CompoundTag data, CallbackInfoReturnable<ScoreboardSaveData> ci) {
        var directory = ServerRuntime.directory();
        if (directory != null && directory.loadBoard(scoreboard, data)) ((ScoreboardSaveData) (Object) this).setDirty();
    }

    @Inject(method = {"save(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/nbt/CompoundTag;", "m_7176_"},
        at = @At("RETURN"), allow = 1)
    private void wawelauth$save(CompoundTag data, CallbackInfoReturnable<CompoundTag> ci) {
        var directory = ServerRuntime.directory();
        if (directory != null) directory.saveBoard(scoreboard, ci.getReturnValue());
    }
}
