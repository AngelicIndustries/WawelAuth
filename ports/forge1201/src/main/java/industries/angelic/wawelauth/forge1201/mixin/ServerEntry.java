package industries.angelic.wawelauth.forge1201.mixin;

import industries.angelic.wawelauth.forge1201.client.ServerIndicator;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ServerSelectionList.OnlineServerEntry.class, remap = false)
abstract class ServerEntry {
    @Unique private final ServerIndicator wawelauth$indicator = new ServerIndicator();

    @Inject(method = {"render", "m_6311_"}, at = @At("TAIL"), allow = 1)
    private void wawelauth$draw(GuiGraphics g, int index, int y, int x, int w, int h, int mx, int my,
                                boolean hovered, float tick, CallbackInfo ci) {
        var entry = (ServerSelectionList.OnlineServerEntry) (Object) this;
        wawelauth$indicator.draw(entry.getServerData(), g, x, y, w, hovered, mx, my);
    }

    @Inject(method = {"mouseClicked", "m_6375_"}, at = @At("HEAD"), cancellable = true, allow = 1)
    private void wawelauth$click(double x, double y, int button, CallbackInfoReturnable<Boolean> ci) {
        var entry = (ServerSelectionList.OnlineServerEntry) (Object) this;
        if (button == 0 && wawelauth$indicator.click(entry, x, y)) ci.setReturnValue(true);
    }
}
