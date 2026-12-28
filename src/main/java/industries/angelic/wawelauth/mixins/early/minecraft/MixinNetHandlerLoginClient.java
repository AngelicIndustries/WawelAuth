package industries.angelic.wawelauth.mixins.early.minecraft;

import net.minecraft.client.network.NetHandlerLoginClient;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.login.server.S02PacketLoginSuccess;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.exceptions.AuthenticationException;
import com.mojang.authlib.minecraft.MinecraftSessionService;

import industries.angelic.wawelauth.wawelclient.ServerPlayerProfile;
import industries.angelic.wawelauth.wawelclient.WawelClient;

@Mixin(NetHandlerLoginClient.class)
public class MixinNetHandlerLoginClient {

    @Shadow
    @Final
    private NetworkManager field_147393_d;

    @Inject(method = "handleLoginSuccess", at = @At("HEAD"), require = 1)
    private void wawelauth$rememberName(S02PacketLoginSuccess packet, CallbackInfo ci) {
        field_147393_d.channel()
            .attr(ServerPlayerProfile.KEY)
            .set(((AccessorLoginSuccess) packet).wawelauth$profile());
    }

    /**
     * Redirect the joinServer() call in handleEncryptionRequest to always
     * route through SessionBridge.
     * <p>
     * All authentication is handled by WawelAuth: there is no vanilla
     * fallback. An active account MUST be set before the connection reaches
     * this point (enforced by MixinGuiConnecting + Step 6 account selection).
     * If no account is active, this throws rather than silently using
     * whatever stale session Minecraft happens to hold.
     */
    @Redirect(
        method = "handleEncryptionRequest",
        at = @At(
            value = "INVOKE",
            target = "Lcom/mojang/authlib/minecraft/MinecraftSessionService;joinServer(Lcom/mojang/authlib/GameProfile;Ljava/lang/String;Ljava/lang/String;)V",
            remap = false))
    private void wawelauth$redirectJoinServer(MinecraftSessionService service, GameProfile profile, String token,
        String serverId) throws AuthenticationException {
        WawelClient client = WawelClient.instance();
        if (client == null || !client.getSessionBridge()
            .hasActiveAccount()) {
            String reason = client != null ? client.getSessionBridge()
                .getLastActivationError() : null;
            if (reason == null) {
                reason = "No WawelAuth account active";
            }
            throw new AuthenticationException(reason);
        }
        client.getSessionBridge()
            .joinServer(profile, token, serverId);
    }
}
