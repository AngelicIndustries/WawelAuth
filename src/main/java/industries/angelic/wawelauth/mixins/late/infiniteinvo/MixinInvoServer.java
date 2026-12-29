package industries.angelic.wawelauth.mixins.late.infiniteinvo;

import java.util.HashMap;

import net.minecraft.entity.player.EntityPlayer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;

import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.compat.PlayerStorageKey;
import industries.angelic.wawelauth.wawelserver.WawelServer;

@Pseudo
@Mixin(targets = "infiniteinvo.network.InvoPacket$HandleServer", remap = false)
public abstract class MixinInvoServer {

    // Only the XP purchase writes a name. Later puts already use the UUID.
    @ModifyArg(
        method = "onMessage",
        at = @At(
            value = "INVOKE",
            target = "Ljava/util/HashMap;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
            ordinal = 0),
        index = 0,
        require = 1,
        allow = 1)
    private Object wawelauth$unlockKey(Object key, @Local EntityPlayer player) {
        return PlayerStorageKey.key(player, (String) key);
    }

    // Without player NBT, stock prefers a name entry and migrates it over any existing UUID entry.
    @WrapOperation(
        method = "onMessage",
        at = @At(value = "INVOKE", target = "Ljava/util/HashMap;containsKey(Ljava/lang/Object;)Z"),
        require = 4,
        allow = 4)
    private boolean wawelauth$ownedUnlocks(HashMap<?, ?> cache, Object key, Operation<Boolean> original,
        @Local EntityPlayer player) {
        if (WawelServer.instance() == null) return original.call(cache, key);
        String uuid = player.getUniqueID()
            .toString();
        if (uuid.equals(key)) return original.call(cache, key);
        if (cache.containsKey(key) && !cache.containsKey(uuid)) {
            WawelAuth.LOG.warn(
                "Unclaimed name-only InfiniteInvo slot unlocks for {} in data/SlotUnlockCache. Entry left untouched.",
                key);
        }
        return false;
    }
}
