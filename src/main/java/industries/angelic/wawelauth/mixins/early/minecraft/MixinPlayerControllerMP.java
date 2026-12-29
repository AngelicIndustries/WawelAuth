package industries.angelic.wawelauth.mixins.early.minecraft;

import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.util.Session;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;

import industries.angelic.wawelauth.wawelclient.ServerPlayerProfile;

// Galacticraft 3.4.41 overwrites this factory at 1000. Its player subclass still uses the same session.
@Mixin(value = PlayerControllerMP.class, priority = 1001)
public class MixinPlayerControllerMP {

    @Shadow
    @Final
    private NetHandlerPlayClient netClientHandler;

    @ModifyExpressionValue(
        method = "func_147493_a",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;getSession()Lnet/minecraft/util/Session;"),
        require = 1,
        allow = 1)
    private Session wawelauth$serverName(Session session) {
        return ServerPlayerProfile.playerSession(
            session,
            netClientHandler.getNetworkManager()
                .channel()
                .attr(ServerPlayerProfile.KEY)
                .get());
    }
}
