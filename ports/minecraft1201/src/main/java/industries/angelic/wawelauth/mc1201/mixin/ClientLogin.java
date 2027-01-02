package industries.angelic.wawelauth.mc1201.mixin;

import java.time.Duration;
import java.util.function.Consumer;

import industries.angelic.wawelauth.mc1201.ServerProfile;
import industries.angelic.wawelauth.mc1201.ServerRuntime;
import industries.angelic.wawelauth.mc1201.client.ClientAccount;
import industries.angelic.wawelauth.mc1201.client.ClientLoader;
import industries.angelic.wawelauth.mc1201.client.ClientAccounts;
import industries.angelic.wawelauth.mc1201.client.WorldAccounts;
import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.login.ClientboundCustomQueryPacket;
import net.minecraft.network.protocol.login.ClientboundGameProfilePacket;
import net.minecraft.network.protocol.login.ServerboundCustomQueryPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientHandshakePacketListenerImpl.class)
abstract class ClientLogin {
    @Unique private ClientAccount wawelauth$account;
    @Unique private User wawelauth$identity;
    @Unique private Connection wawelauth$connection;
    @Unique private volatile boolean wawelauth$joined;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void wawelauth$attach(Connection connection, Minecraft mc, ServerData server, Screen parent,
                                  boolean newWorld, Duration loadDuration, Consumer<Component> update, CallbackInfo ci) {
        wawelauth$connection = connection;
        wawelauth$account = ClientAccounts.attach((ClientAccounts.AccountConnection) connection, server, mc.getUser());
        WorldAccounts.attach(mc, connection);
        wawelauth$identity = wawelauth$account == null ? mc.getUser() : wawelauth$account.identity();
    }

    @Inject(method = {"authenticateServer", "m_104531_"}, at = @At("HEAD"), cancellable = true, allow = 1)
    private void wawelauth$authenticate(String hash, CallbackInfoReturnable<Component> ci) {
        if (wawelauth$account == null || wawelauth$account.nativeSession()) return;
        if (wawelauth$account.offline()) {
            ci.setReturnValue(Component.translatable("wawelauth.gui.server_picker.online_required"));
            return;
        }
        try {
            ClientAccounts.join(wawelauth$account, hash);
            wawelauth$joined = true;
            ci.setReturnValue(null);
        } catch (java.io.IOException | RuntimeException failure) {
            ci.setReturnValue(Component.literal("Provider sign-in failed. Sign in again in Wawel Auth."));
        }
    }

    // Observe every exit. Vanilla returns null on success and a distinct component for each failure.
    @Inject(method = {"authenticateServer", "m_104531_"}, at = @At("RETURN"), require = 1)
    private void wawelauth$nativeResult(String hash, CallbackInfoReturnable<Component> ci) {
        if (wawelauth$account != null && wawelauth$account.nativeSession()) {
            wawelauth$joined = ci.getReturnValue() == null;
        }
    }

    // Velocity finishes client login before connecting to Forge. Negotiate on this channel only.
    @Inject(method = {"handleCustomQuery", "m_7254_"}, at = @At("HEAD"), cancellable = true, allow = 1)
    private void wawelauth$names(ClientboundCustomQueryPacket packet, CallbackInfo ci) {
        if (!ServerRuntime.NAMES.equals(packet.getIdentifier())) return;
        var data = packet.getData();
        boolean supported = data.readableBytes() == 1 && data.readByte() == 1;
        ServerRuntime.channel(wawelauth$connection).attr(ServerRuntime.PROXY_NAMES).set(supported);
        var reply = supported ? new FriendlyByteBuf(Unpooled.buffer(1)).writeVarInt(1) : null;
        wawelauth$connection.send(new ServerboundCustomQueryPacket(packet.getTransactionId(), reply));
        ci.cancel();
    }

    @Inject(method = {"handleGameProfile", "m_7056_"}, at = @At("HEAD"), cancellable = true, allow = 1)
    private void wawelauth$checkProfile(ClientboundGameProfilePacket packet, CallbackInfo ci) {
        var profile = packet.getGameProfile();
        boolean renamed = ServerProfile.renamed(profile);
        if (wawelauth$account == null && !renamed) return;
        var user = wawelauth$identity;
        String issuer = wawelauth$account == null ? null : wawelauth$account.issuer();
        boolean offline = wawelauth$account != null && wawelauth$account.offline();
        if ((wawelauth$account != null && !offline && !wawelauth$joined)
            || (offline && (renamed || ServerProfile.issuer(profile) != null))
            || !ServerProfile.matches(profile, ServerRuntime.assignedNames(wawelauth$connection),
                user.getProfileId(), user.getName(), issuer)) {
            wawelauth$connection.disconnect(Component.literal("Server did not confirm the selected Wawel Auth account."));
            ci.cancel();
            return;
        }
        if (renamed) {
            var assigned = new User(profile.getName(), user.getUuid(), user.getAccessToken(),
                user.getXuid(), user.getClientId(), user.getType());
            ClientLoader.profile(assigned, profile.getProperties());
            ((ClientAccounts.AccountConnection) wawelauth$connection).wawelauth$assign(assigned);
        }
    }
}
