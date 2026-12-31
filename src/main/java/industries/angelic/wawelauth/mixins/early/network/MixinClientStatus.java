package industries.angelic.wawelauth.mixins.early.network;

import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.ServerStatusResponse;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import cpw.mods.fml.client.FMLClientHandler;
import industries.angelic.wawelauth.wawelclient.WawelPingClientHooks;
import industries.angelic.wawelauth.wawelnet.GameNetwork;

@Mixin(value = FMLClientHandler.class, remap = false)
public abstract class MixinClientStatus {

    @Inject(method = "bindServerListData", at = @At("TAIL"), require = 1)
    private void wawelauth$readStatus(ServerData data, ServerStatusResponse response, CallbackInfo ci) {
        WawelPingClientHooks.receive(data, ((GameNetwork.StatusData) response).wawelauth$getPayload());
    }
}
