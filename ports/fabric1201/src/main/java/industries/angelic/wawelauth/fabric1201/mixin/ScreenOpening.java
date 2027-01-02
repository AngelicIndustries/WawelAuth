package industries.angelic.wawelauth.fabric1201.mixin;

import industries.angelic.wawelauth.mc1201.client.PluginControls;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(Minecraft.class)
abstract class ScreenOpening {
    @ModifyVariable(method = "setScreen", at = @At("HEAD"), argsOnly = true)
    private Screen wawelauth$opening(Screen screen) {
        return PluginControls.opening(screen);
    }
}
