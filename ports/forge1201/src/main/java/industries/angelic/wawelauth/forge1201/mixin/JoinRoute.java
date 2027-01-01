package industries.angelic.wawelauth.forge1201.mixin;

import industries.angelic.wawelauth.forge1201.client.ServerProxy;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxySettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Capture the actual join's entry without global "next connection" state or synthetic field names. */
@Mixin(targets = "net.minecraft.client.gui.screens.ConnectScreen$1", remap = false)
abstract class JoinRoute implements ServerProxy.Join {
    @Unique private ProviderProxySettings wawelauth$route;

    @Inject(method = "<init>", at = @At("RETURN"), allow = 1)
    private void wawelauth$capture(ConnectScreen screen, String name, ServerAddress address, Minecraft game,
                                   ServerData server, CallbackInfo ci) {
        wawelauth$route = ServerProxy.settings(server);
    }

    public ProviderProxySettings wawelauth$proxy() {
        return wawelauth$route;
    }
}
