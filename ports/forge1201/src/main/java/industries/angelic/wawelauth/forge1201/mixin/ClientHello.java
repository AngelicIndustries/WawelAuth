package industries.angelic.wawelauth.forge1201.mixin;

import java.util.Optional;

import industries.angelic.wawelauth.forge1201.client.ClientAccount;
import industries.angelic.wawelauth.forge1201.client.ClientAccounts.AccountConnection;
import net.minecraft.client.User;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(value = Connection.class, remap = false)
public abstract class ClientHello implements AccountConnection {
    @Unique private volatile ClientAccount wawelauth$selected;
    @Unique private volatile User wawelauth$user;

    @Override
    public void wawelauth$assign(User user) {
        wawelauth$user = user;
    }

    @Override
    public User wawelauth$user() {
        return wawelauth$user;
    }

    @Override
    public void wawelauth$bind(ClientAccount account) {
        wawelauth$selected = account;
        wawelauth$user = account == null ? null : account.identity();
    }

    @Override
    public ClientAccount wawelauth$account() {
        return wawelauth$selected;
    }

    @ModifyVariable(method = {"send(Lnet/minecraft/network/protocol/Packet;)V",
        "m_129512_(Lnet/minecraft/network/protocol/Packet;)V"}, at = @At("HEAD"), argsOnly = true, allow = 1)
    private Packet<?> wawelauth$hello(Packet<?> packet) {
        if (!(packet instanceof ServerboundHelloPacket)) return packet;
        var account = wawelauth$selected;
        if (account == null) return packet;
        var user = account.identity();
        return new ServerboundHelloPacket(user.getName(), Optional.of(user.getProfileId()));
    }
}
