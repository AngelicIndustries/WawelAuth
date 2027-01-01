package industries.angelic.wawelauth.mixins.early.minecraft;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.multiplayer.ServerData;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import cpw.mods.fml.client.FMLClientHandler;
import industries.angelic.wawelauth.client.gui.AccountNavigator;
import industries.angelic.wawelauth.client.picker.AccountPicker;
import industries.angelic.wawelauth.wawelclient.IServerDataExt;
import industries.angelic.wawelauth.wawelclient.ServerBindingPersistence;
import industries.angelic.wawelauth.wawelclient.WawelClient;

/** Ask once before starting a saved server, Direct Connect or LAN join. */
@Mixin(value = FMLClientHandler.class, remap = false)
public class MixinFMLClientHandlerChooseAccount {

    @Inject(method = "connectToServer", at = @At("HEAD"), cancellable = true)
    private void wawelauth$chooseAccountFirst(GuiScreen parent, ServerData serverData, CallbackInfo ci) {
        WawelClient client = WawelClient.instance();
        if (client == null || !(serverData instanceof IServerDataExt ext)) {
            return;
        }
        ServerBindingPersistence.clearMissingBinding(serverData, client.getAccountManager());
        if (AccountPicker.isBound(ext.getWawelAccountId())
            && !ServerBindingPersistence.isRetargetedServerEntry(serverData)) return;
        ci.cancel();
        AccountNavigator.openForJoin(parent, serverData);
    }
}
