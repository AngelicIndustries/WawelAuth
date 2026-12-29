package industries.angelic.wawelauth.mixins.late.hqm;

import java.io.File;
import java.util.HashMap;
import java.util.List;

import net.minecraft.world.WorldServer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;

import industries.angelic.wawelauth.compat.HqmLegacyNames;

@Pseudo
@Mixin(targets = "hardcorequesting.QuestingData", remap = false)
public abstract class MixinQuestingData {

    @Shadow
    private static HashMap<String, ?> data;
    @Shadow
    private static List<?> teams;

    // HQM discards the loader's result. A failed read must not look like an empty roster.
    @ModifyExpressionValue(
        method = "load",
        at = @At(value = "INVOKE", target = "Lhardcorequesting/network/FileHelper;loadData(Ljava/io/File;)Z"),
        require = 1,
        allow = 1)
    private static boolean wawelauth$observeRead(boolean success, @Share("failed") LocalBooleanRef failed) {
        failed.set(!success);
        return success;
    }

    @Inject(method = "load", at = @At("RETURN"), require = 1)
    private static void wawelauth$roster(File world, WorldServer server, CallbackInfo ci,
        @Share("failed") LocalBooleanRef failed) {
        HqmLegacyNames.loaded(world, failed.get(), data.keySet(), teams);
    }
}
