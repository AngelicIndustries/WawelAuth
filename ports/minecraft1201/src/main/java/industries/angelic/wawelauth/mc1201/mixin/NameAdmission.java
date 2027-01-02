package industries.angelic.wawelauth.mc1201.mixin;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import industries.angelic.wawelauth.mc1201.LoginDirectory;
import industries.angelic.wawelauth.mc1201.VelocityBackend;
import industries.angelic.wawelauth.mc1201.ServerRuntime;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.login.ServerboundCustomQueryPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLoginPacketListenerImpl.class)
abstract class NameAdmission {
    @Unique private Connection wawelauth$connection;
    @Unique private volatile VelocityBackend.Login wawelauth$transfer;
    @Unique private LoginDirectory wawelauth$directory;
    @Unique private ServerNames.Reservation wawelauth$reservation;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void wawelauth$connection(MinecraftServer server, Connection connection, CallbackInfo ci) {
        wawelauth$connection = connection;
    }

    @Inject(method = {"handleCustomQueryPacket", "m_7223_"}, at = @At("HEAD"), cancellable = true, allow = 1)
    private void wawelauth$forwarded(ServerboundCustomQueryPacket packet, CallbackInfo ci) {
        var transfer = wawelauth$transfer;
        if (transfer != null && packet.getTransactionId() == VelocityBackend.QUERY) {
            transfer.reply(packet.getData());
            ci.cancel();
        }
    }

    // Development and SRG names for 1.20.1. Each injection must match exactly once.
    @Inject(method = {"handleAcceptedLogin", "m_10055_"}, at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void wawelauth$reserve(CallbackInfo ci) {
        var login = (ServerLoginPacketListenerImpl) (Object) this;
        var backend = ServerRuntime.backend();
        if (backend != null) {
            if (wawelauth$transfer == null) {
                if (!backend.accepts(ServerRuntime.channel(wawelauth$connection))) {
                    login.disconnect(Component.literal("This server requires a proxy connection."));
                } else {
                    wawelauth$transfer = backend.new Login(wawelauth$connection, login.gameProfile.getName());
                    wawelauth$transfer.request();
                }
                ci.cancel();
            } else if (!wawelauth$transfer.ready(login)) ci.cancel();
            return;
        }
        var directory = ServerRuntime.directory();
        if (directory == null || wawelauth$connection.isMemoryConnection()) return;
        try {
            GameProfile verified = login.gameProfile;
            var reservation = directory.reserve(verified);
            ServerRuntime.channel(wawelauth$connection).closeFuture().addListener(future -> reservation.close());
            if (!reservation.entry.name.equals(verified.getName()) && !ServerRuntime.assignedNames(wawelauth$connection)) {
                reservation.close();
                login.disconnect(Component.literal("Your server name is " + reservation.entry.name
                    + ". This client needs assigned-name support to join."));
                ci.cancel();
                return;
            }
            wawelauth$directory = directory;
            wawelauth$reservation = reservation;
            login.gameProfile = directory.assigned(verified, reservation.entry);
        } catch (IllegalStateException refusal) {
            login.disconnect(Component.literal(refusal.getMessage()));
            ci.cancel();
        }
    }

    // Vanilla has checked bans, whitelist and capacity before constructing the success packet.
    @Inject(method = {"handleAcceptedLogin", "m_10055_"}, at = @At(value = "NEW",
        target = "net/minecraft/network/protocol/login/ClientboundGameProfilePacket"),
        cancellable = true, require = 1, allow = 1)
    private void wawelauth$admit(CallbackInfo ci) {
        if (wawelauth$reservation == null) return;
        try {
            wawelauth$reservation.admit();
            wawelauth$directory.publishOwnerTexture();
        } catch (RuntimeException error) {
            LogUtils.getLogger().error("Failed to commit server name", error);
            ((ServerLoginPacketListenerImpl) (Object) this).disconnect(Component.literal("Could not save server name."));
            ci.cancel();
        }
    }
}
