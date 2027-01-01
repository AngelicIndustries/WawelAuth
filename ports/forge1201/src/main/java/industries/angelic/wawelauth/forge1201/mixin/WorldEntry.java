package industries.angelic.wawelauth.forge1201.mixin;

import industries.angelic.wawelauth.forge1201.client.WorldAccounts;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.worldselection.WorldSelectionList;
import net.minecraft.world.level.storage.LevelSummary;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = WorldSelectionList.WorldListEntry.class, remap = false)
abstract class WorldEntry {
    @Unique private WorldAccounts wawelauth$world;
    @Unique private int wawelauth$x, wawelauth$y;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void wawelauth$init(WorldSelectionList outer, WorldSelectionList list, LevelSummary summary, CallbackInfo ci) {
        if (summary.isDisabled() || !WorldAccounts.available()) return;
        var saves = Minecraft.getInstance().getLevelSource().getBaseDir();
        wawelauth$world = new WorldAccounts(saves.resolve(summary.getLevelId()).toFile());
    }

    @Unique private boolean wawelauth$hover(double x, double y) {
        return x >= wawelauth$x && x < wawelauth$x + 20 && y >= wawelauth$y && y < wawelauth$y + 20;
    }

    @Inject(method = {"render", "m_6311_"}, at = @At("TAIL"), allow = 1)
    private void wawelauth$face(GuiGraphics g, int index, int y, int x, int w, int h, int mx, int my,
                                 boolean hovered, float tick, CallbackInfo ci) {
        if (wawelauth$world == null) return;
        wawelauth$x = x + w - 24;
        wawelauth$y = y + (h - 20) / 2;
        wawelauth$world.draw(Minecraft.getInstance().screen, g, wawelauth$x, wawelauth$y, hovered && wawelauth$hover(mx, my));
    }

    @Inject(method = {"mouseClicked", "m_6375_"}, at = @At("HEAD"), cancellable = true, allow = 1)
    private void wawelauth$click(double x, double y, int button, CallbackInfoReturnable<Boolean> ci) {
        if (button != 0 || wawelauth$world == null || !wawelauth$hover(x, y)) return;
        var entry = (WorldSelectionList.WorldListEntry) (Object) this;
        wawelauth$world.open(Minecraft.getInstance().screen, entry.getLevelName());
        ci.setReturnValue(true);
    }
}
