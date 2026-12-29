package industries.angelic.wawelauth.mixins.late.infiniteinvo;

import java.util.HashMap;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import industries.angelic.wawelauth.wawelserver.WawelServer;

@Pseudo
@Mixin(targets = "infiniteinvo.handlers.EventHandler", remap = false)
public abstract class MixinEventHandler {

    // Each death path removes the name first and then the UUID. Keep unclaimed legacy entries.
    @WrapOperation(
        method = { "onEntityLiving", "onEntityDeath" },
        at = @At(
            value = "INVOKE",
            target = "Ljava/util/HashMap;remove(Ljava/lang/Object;)Ljava/lang/Object;",
            ordinal = 0),
        require = 2,
        allow = 2)
    private Object wawelauth$keepLegacyUnlocks(HashMap<?, ?> cache, Object key, Operation<Object> original) {
        return WawelServer.instance() == null ? original.call(cache, key) : null;
    }
}
