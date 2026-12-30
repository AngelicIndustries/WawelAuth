package industries.angelic.wawelauth.mixins.early.minecraft;

import net.minecraft.network.NetworkManager;
import net.minecraft.server.network.NetHandlerLoginServer;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.mojang.authlib.GameProfile;

import industries.angelic.wawelauth.wawelserver.ProxyBackend;

@Mixin(NetHandlerLoginServer.class)
public abstract class MixinBackendLogin implements ProxyBackend.LoginGuard {

    @Shadow
    @Final
    public NetworkManager field_147333_a;

    @Shadow
    private GameProfile field_147337_i;

    @Inject(method = "func_147326_c", at = @At("HEAD"), cancellable = true, require = 1)
    private void wawelauth$inspect(CallbackInfo ci) {
        if (!ProxyBackend.inspect((NetHandlerLoginServer) (Object) this, field_147333_a, field_147337_i)) ci.cancel();
    }
}
