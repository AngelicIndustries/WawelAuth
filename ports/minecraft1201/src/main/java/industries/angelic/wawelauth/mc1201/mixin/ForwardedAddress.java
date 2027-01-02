package industries.angelic.wawelauth.mc1201.mixin;

import java.net.InetSocketAddress;
import java.net.SocketAddress;

import industries.angelic.wawelauth.mc1201.VelocityBackend;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Vanilla sees the forwarded player IP. The channel retains the physical peer for admission checks. */
@Mixin(Connection.class)
abstract class ForwardedAddress implements VelocityBackend.Address {
    @Shadow(aliases = "f_129469_") private SocketAddress address;

    @Override public void wawelauth$address(InetSocketAddress player) {
        address = player;
    }
}
