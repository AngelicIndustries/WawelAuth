package industries.angelic.wawelauth.mixins.late.nei;

import java.io.File;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import com.llamalad7.mixinextras.sugar.Local;

import industries.angelic.wawelauth.compat.nei.NeiSaveDirectory;

@Pseudo
@Mixin(targets = "codechicken.nei.PlayerSave", remap = false)
public abstract class MixinPlayerSave {

    @ModifyArg(
        method = "<init>(Ljava/lang/String;Ljava/io/File;)V",
        at = @At(value = "INVOKE", target = "Ljava/io/File;<init>(Ljava/io/File;Ljava/lang/String;)V"),
        index = 1,
        require = 1,
        allow = 1)
    private String wawelauth$saveFile(String filename, @Local(argsOnly = true) File directory) {
        return directory instanceof NeiSaveDirectory owned ? owned.filename(filename) : filename;
    }
}
