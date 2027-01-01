package industries.angelic.wawelauth.forge1201.mixin;

import java.util.Map;

import com.mojang.authlib.minecraft.MinecraftProfileTexture.Type;
import industries.angelic.wawelauth.forge1201.client.PlayerTextures;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = PlayerInfo.class, remap = false)
abstract class PlayerAppearance implements PlayerTextures.Appearance {
    @Shadow(aliases = "f_105299_") @Final private Map<Type, ResourceLocation> textureLocations;
    @Shadow(aliases = "f_105302_") private boolean pendingTextures;
    @Shadow(aliases = "f_105303_") private String skinModel;

    @Override
    public void wawelauth$resetTextures() {
        textureLocations.values().forEach(PlayerTextures::release);
        textureLocations.clear();
        skinModel = null;
        pendingTextures = false;
    }
}
