package industries.angelic.wawelauth.forge1201.mixin;

import industries.angelic.wawelauth.forge1201.client.ServerBinding;
import industries.angelic.wawelauth.forge1201.client.ServerProxy;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ServerData.class, remap = false)
abstract class ServerAccount implements ServerBinding.Entry, ServerProxy.Entry {
    @Unique private volatile ServerProxy wawelauth$proxy;

    public ServerProxy wawelauth$route() { return wawelauth$proxy; }
    public void wawelauth$route(ServerProxy route) { wawelauth$proxy = route; }

    @Unique private volatile ServerBinding wawelauth$binding;

    public ServerBinding wawelauth$getBinding() {
        return wawelauth$binding;
    }

    public void wawelauth$setBinding(ServerBinding binding) {
        wawelauth$binding = binding;
    }

    @Inject(method = {"write", "m_105378_"}, at = @At("RETURN"), allow = 1)
    private void wawelauth$write(CallbackInfoReturnable<CompoundTag> ci) {
        if (wawelauth$proxy != null) wawelauth$proxy.write(ci.getReturnValue(), ((ServerData) (Object) this).ip);
        var binding = wawelauth$binding;
        if (binding != null) binding.write(ci.getReturnValue());
    }

    @Inject(method = {"read", "m_105385_"}, at = @At("RETURN"), allow = 1)
    private static void wawelauth$read(CompoundTag tag, CallbackInfoReturnable<ServerData> ci) {
        ((ServerProxy.Entry) ci.getReturnValue()).wawelauth$route(ServerProxy.read(tag));
        ((ServerBinding.Entry) ci.getReturnValue()).wawelauth$setBinding(ServerBinding.read(tag));
    }
}
