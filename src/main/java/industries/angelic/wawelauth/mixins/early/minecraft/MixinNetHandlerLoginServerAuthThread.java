package industries.angelic.wawelauth.mixins.early.minecraft;

import net.minecraft.server.network.NetHandlerLoginServer;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.exceptions.AuthenticationUnavailableException;
import com.mojang.authlib.minecraft.MinecraftSessionService;

import industries.angelic.wawelauth.core.ServerPatchPlan;
import industries.angelic.wawelauth.core.ServerPatches;
import industries.angelic.wawelauth.wawelserver.LocalSessionVerifier;

/**
 * Redirect dedicated-server username verification in the login auth thread.
 * <p>
 * Targets NetHandlerLoginServer$1.run(), where vanilla calls:
 * MinecraftSessionService.hasJoinedServer(...)
 */
@Mixin(targets = "net.minecraft.server.network.NetHandlerLoginServer$1")
public class MixinNetHandlerLoginServerAuthThread implements ServerPatchPlan.Login {

    @Shadow(remap = false, aliases = { "this$0" })
    @Final
    private NetHandlerLoginServer field_151292_a;

    @Redirect(
        method = "run",
        at = @At(
            value = "INVOKE",
            target = "Lcom/mojang/authlib/minecraft/MinecraftSessionService;hasJoinedServer(Lcom/mojang/authlib/GameProfile;Ljava/lang/String;)Lcom/mojang/authlib/GameProfile;"),
        remap = false,
        require = 1,
        allow = 1)
    private GameProfile wawelauth$redirectHasJoined(MinecraftSessionService service, GameProfile profile,
        String serverId) throws AuthenticationUnavailableException {
        ServerPatches.executed(ServerPatchPlan.Hook.FORGE_LOGIN);
        return LocalSessionVerifier.hasJoinedServer(profile, serverId, service, field_151292_a.field_147333_a);
    }

    @Redirect(
        method = "run",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/network/NetHandlerLoginServer;func_147322_a(Ljava/lang/String;)V"),
        require = 2,
        allow = 2)
    // NetHandlerLoginServer.disconnect
    private void wawelauth$customDisconnectReason(NetHandlerLoginServer handler, String reason) {
        handler.func_147322_a(LocalSessionVerifier.consumeDisconnectReason(reason)); // NetHandlerLoginServer.disconnect
    }

    @Redirect(
        method = "run",
        at = @At(value = "INVOKE", target = "Lcom/mojang/authlib/GameProfile;getName()Ljava/lang/String;"),
        remap = false,
        require = 3,
        allow = 3)
    private String wawelauth$safeProfileName(GameProfile profile) {
        if (profile == null) {
            return "<unknown>";
        }
        String name = profile.getName();
        return name == null ? "<unknown>" : name;
    }
}
