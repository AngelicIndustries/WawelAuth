package industries.angelic.wawelauth.mc1201.mixin;

import java.io.File;

import com.mojang.blaze3d.platform.NativeImage;
import industries.angelic.wawelauth.mc1201.client.PlayerTextures;
import net.minecraft.client.renderer.texture.HttpTexture;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(HttpTexture.class)
abstract class SkinProcessor implements PlayerTextures.SkinProcessor {
    @Shadow(aliases = "f_117994_") @Final private File file;

    @Override public File wawelauth$cacheFile() {
        return file;
    }

    @Shadow(aliases = "m_118032_")
    private NativeImage processLegacySkin(NativeImage image) {
        throw new AssertionError();
    }

    @Override
    public NativeImage wawelauth$prepare(NativeImage image) {
        return processLegacySkin(image);
    }
}
