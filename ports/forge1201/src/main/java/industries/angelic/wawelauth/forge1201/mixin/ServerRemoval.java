package industries.angelic.wawelauth.forge1201.mixin;

import industries.angelic.wawelauth.forge1201.client.OrphanProvider;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import net.minecraft.client.multiplayer.ServerData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only the player's confirmed Delete action can trigger a provider cleanup offer. */
@Mixin(value = JoinMultiplayerScreen.class, remap = false)
abstract class ServerRemoval {
    @Unique private ServerData wawelauth$removed;

    @Inject(method = {"deleteCallback", "m_99711_"}, at = @At("HEAD"), allow = 1)
    private void wawelauth$beforeDelete(boolean confirmed, CallbackInfo ci) {
        wawelauth$removed = null;
        if (!confirmed) return;
        for (var widget : ((JoinMultiplayerScreen) (Object) this).children()) {
            if (widget instanceof ServerSelectionList list
                && list.getSelected() instanceof ServerSelectionList.OnlineServerEntry selected)
                wawelauth$removed = selected.getServerData();
        }
    }

    @Inject(method = {"deleteCallback", "m_99711_"}, at = @At("RETURN"), allow = 1)
    private void wawelauth$afterDelete(boolean confirmed, CallbackInfo ci) {
        var removed = wawelauth$removed;
        wawelauth$removed = null;
        if (removed != null) OrphanProvider.deleted((JoinMultiplayerScreen) (Object) this, removed);
    }
}
