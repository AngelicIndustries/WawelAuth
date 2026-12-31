package industries.angelic.wawelauth.mixins.early.network;

import net.minecraft.client.network.OldServerPinger;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import industries.angelic.wawelauth.wawelnet.GameNetwork;

@Mixin(OldServerPinger.class)
public abstract class MixinServerPinger {

    // Request metadata using AngelLib's virtual port. Keep the hostname intact for relays such as e4mc.
    @ModifyArg(
        method = "func_147224_a",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/network/handshake/client/C00Handshake;<init>(ILjava/lang/String;ILnet/minecraft/network/EnumConnectionState;)V"),
        index = 2,
        require = 1,
        allow = 1)
    private int wawelauth$statusPort(int original) {
        return GameNetwork.STATUS_PORT;
    }
}
