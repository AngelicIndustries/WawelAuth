package industries.angelic.wawelauth.forge1201.mixin;

import industries.angelic.wawelauth.forge1201.client.ServerBinding;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ServerData.class, remap = false)
abstract class ServerAccount implements ServerBinding.Entry {
    @Unique private volatile ServerBinding wawelauth$binding;

    public ServerBinding wawelauth$getBinding() {
        return wawelauth$binding;
    }

    public void wawelauth$setBinding(ServerBinding binding) {
        wawelauth$binding = binding;
    }

    @Inject(method = {"write", "m_105378_"}, at = @At("RETURN"), allow = 1)
    private void wawelauth$write(CallbackInfoReturnable<CompoundTag> ci) {
        var binding = wawelauth$binding;
        if (binding != null) binding.write(ci.getReturnValue());
    }

    @Inject(method = {"read", "m_105385_"}, at = @At("RETURN"), allow = 1)
    private static void wawelauth$read(CompoundTag tag, CallbackInfoReturnable<ServerData> ci) {
        ((ServerBinding.Entry) ci.getReturnValue()).wawelauth$setBinding(ServerBinding.read(tag));
    }
}
