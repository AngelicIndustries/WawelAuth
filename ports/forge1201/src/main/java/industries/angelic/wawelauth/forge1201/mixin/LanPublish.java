package industries.angelic.wawelauth.forge1201.mixin;

import industries.angelic.wawelauth.forge1201.WawelForge;
import industries.angelic.wawelauth.forge1201.client.WorldAccounts;
import net.minecraft.client.server.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Covers both Open to LAN and /publish. Install the world's policy before the listener opens. */
@Mixin(value = IntegratedServer.class, remap = false)
abstract class LanPublish {
    @Unique private boolean wawelauth$opening;

    @Inject(method = {"publishServer", "m_7386_"}, at = @At("HEAD"), cancellable = true, allow = 1)
    private void wawelauth$prepare(CallbackInfoReturnable<Boolean> ci) {
        if (!WorldAccounts.prepareLan((IntegratedServer) (Object) this)) ci.setReturnValue(false);
        else wawelauth$opening = true;
    }

    @Inject(method = {"publishServer", "m_7386_"}, at = @At("RETURN"))
    private void wawelauth$result(CallbackInfoReturnable<Boolean> ci) {
        if (wawelauth$opening && !ci.getReturnValueZ()) WawelForge.closeDirectory();
        wawelauth$opening = false;
    }
}
