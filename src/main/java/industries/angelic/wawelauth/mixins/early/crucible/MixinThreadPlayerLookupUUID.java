package industries.angelic.wawelauth.mixins.early.crucible;

import net.minecraft.server.network.NetHandlerLoginServer;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.exceptions.AuthenticationUnavailableException;
import com.mojang.authlib.minecraft.MinecraftSessionService;

import industries.angelic.wawelauth.core.ServerPatchPlan;
import industries.angelic.wawelauth.core.ServerPatches;
import industries.angelic.wawelauth.wawelserver.LocalSessionVerifier;

/** Use WA for the profile lookup. Keep Crucible's pre-login events and admission decisions intact. */
@Pseudo
@Mixin(targets = "net.minecraft.server.network.ThreadPlayerLookupUUID", remap = false)
public abstract class MixinThreadPlayerLookupUUID implements ServerPatchPlan.Login {

    @Shadow(remap = false, aliases = { "this$0" })
    @Final
    private NetHandlerLoginServer field_151292_a;

    @Redirect(
        method = "run",
        at = @At(
            value = "INVOKE",
            target = "Lcom/mojang/authlib/minecraft/MinecraftSessionService;hasJoinedServer(Lcom/mojang/authlib/GameProfile;Ljava/lang/String;)Lcom/mojang/authlib/GameProfile;"),
        require = 1,
        allow = 1)
    private GameProfile wawelauth$verify(MinecraftSessionService service, GameProfile profile, String serverId)
        throws AuthenticationUnavailableException {
        ServerPatches.executed(ServerPatchPlan.Hook.CRUCIBLE_LOGIN);
        return LocalSessionVerifier.hasJoinedServer(profile, serverId, service, field_151292_a.field_147333_a);
    }

    @ModifyArg(
        method = "run",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/network/NetHandlerLoginServer;func_147322_a(Ljava/lang/String;)V"),
        index = 0,
        require = 3,
        allow = 3)
    private String wawelauth$reason(String reason) {
        return LocalSessionVerifier.consumeDisconnectReason(reason);
    }
}
