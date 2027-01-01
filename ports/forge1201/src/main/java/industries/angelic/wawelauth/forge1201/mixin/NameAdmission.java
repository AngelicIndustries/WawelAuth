package industries.angelic.wawelauth.forge1201.mixin;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import industries.angelic.wawelauth.forge1201.LoginDirectory;
import industries.angelic.wawelauth.forge1201.WawelForge;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ServerLoginPacketListenerImpl.class, remap = false)
abstract class NameAdmission {
    @Unique private Connection wawelauth$connection;
    @Unique private LoginDirectory wawelauth$directory;
    @Unique private ServerNames.Reservation wawelauth$reservation;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void wawelauth$connection(MinecraftServer server, Connection connection, CallbackInfo ci) {
        wawelauth$connection = connection;
    }

    // Development and SRG names for 1.20.1. Each injection must match exactly once.
    @Inject(method = {"handleAcceptedLogin", "m_10055_"}, at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void wawelauth$reserve(CallbackInfo ci) {
        var directory = WawelForge.directory();
        if (directory == null || wawelauth$connection.isMemoryConnection()) return;
        var login = (ServerLoginPacketListenerImpl) (Object) this;
        try {
            GameProfile verified = login.gameProfile;
            var reservation = directory.reserve(verified);
            wawelauth$connection.channel().closeFuture().addListener(future -> reservation.close());
            if (!reservation.entry.name.equals(verified.getName()) && !WawelForge.assignedNames(wawelauth$connection)) {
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
