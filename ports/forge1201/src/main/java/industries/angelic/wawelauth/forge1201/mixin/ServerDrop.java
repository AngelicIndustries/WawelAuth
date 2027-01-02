package industries.angelic.wawelauth.forge1201.mixin;

import java.nio.file.Path;
import java.util.List;

import industries.angelic.wawelauth.forge1201.client.ServerDropScreen;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Screen.class, remap = false)
abstract class ServerDrop {
    @Inject(method = {"onFilesDrop", "m_7400_"}, at = @At("TAIL"), allow = 1)
    private void wawelauth$serverLink(List<Path> paths, CallbackInfo ci) {
        ServerDropScreen.dropped((Screen) (Object) this, paths);
    }
}
