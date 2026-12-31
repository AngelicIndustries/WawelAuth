package industries.angelic.wawelauth.forge1201.mixin;

import java.time.Duration;
import java.util.function.Consumer;

import com.mojang.authlib.exceptions.AuthenticationException;
import industries.angelic.wawelauth.forge1201.client.ClientAccount;
import industries.angelic.wawelauth.forge1201.client.ClientAccounts;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.login.ClientboundGameProfilePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ClientHandshakePacketListenerImpl.class, remap = false)
abstract class ClientLogin {
    @Unique private ClientAccount wawelauth$account;
    @Unique private Connection wawelauth$connection;
    @Unique private volatile boolean wawelauth$joined;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void wawelauth$attach(Connection connection, Minecraft mc, ServerData server, Screen parent,
                                  boolean newWorld, Duration loadDuration, Consumer<Component> update, CallbackInfo ci) {
        wawelauth$connection = connection;
        wawelauth$account = ClientAccounts.attach((ClientAccounts.AccountConnection) connection, server);
    }

    @Inject(method = {"authenticateServer", "m_104531_"}, at = @At("HEAD"), cancellable = true, allow = 1)
    private void wawelauth$authenticate(String hash, CallbackInfoReturnable<Component> ci) {
        if (wawelauth$account == null) return;
        try {
            wawelauth$account.join(hash);
            wawelauth$joined = true;
            ci.setReturnValue(null);
        } catch (AuthenticationException | RuntimeException failure) {
            ci.setReturnValue(Component.literal("Provider sign-in failed. Sign in again in Wawel Auth."));
        }
    }

    @Inject(method = {"handleGameProfile", "m_7056_"}, at = @At("HEAD"), cancellable = true, allow = 1)
    private void wawelauth$checkProfile(ClientboundGameProfilePacket packet, CallbackInfo ci) {
        if (wawelauth$account == null) return;
        if (!wawelauth$joined || !wawelauth$account.matches(packet.getGameProfile())) {
            wawelauth$connection.disconnect(Component.literal("Server did not confirm the selected Wawel Auth account."));
            ci.cancel();
        }
    }
}
