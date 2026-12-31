package industries.angelic.wawelauth.forge1201.mixin;

import com.mojang.authlib.GameProfile;
import industries.angelic.wawelauth.forge1201.client.PlayerTextures;
import net.minecraft.client.resources.SkinManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = SkinManager.class, remap = false)
abstract class ProviderSkins {
    @Inject(method = {"registerSkins", "m_118817_"}, at = @At("HEAD"), cancellable = true, allow = 1)
    private void wawelauth$register(GameProfile profile, SkinManager.SkinTextureCallback callback, boolean secure,
                                    CallbackInfo ci) {
        if (secure && PlayerTextures.register(profile, callback)) ci.cancel();
    }
}
