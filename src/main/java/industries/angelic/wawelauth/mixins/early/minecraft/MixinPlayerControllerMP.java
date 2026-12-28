package industries.angelic.wawelauth.mixins.early.minecraft;

import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.util.Session;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import industries.angelic.wawelauth.wawelclient.ServerPlayerProfile;

@Mixin(PlayerControllerMP.class)
public class MixinPlayerControllerMP {

    @Shadow
    @Final
    private NetHandlerPlayClient netClientHandler;

    @ModifyArg(
        method = "func_147493_a",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/entity/EntityClientPlayerMP;<init>(Lnet/minecraft/client/Minecraft;Lnet/minecraft/world/World;Lnet/minecraft/util/Session;Lnet/minecraft/client/network/NetHandlerPlayClient;Lnet/minecraft/stats/StatFileWriter;)V"),
        index = 2,
        require = 1)
    private Session wawelauth$serverName(Session session) {
        return ServerPlayerProfile.playerSession(
            session,
            netClientHandler.getNetworkManager()
                .channel()
                .attr(ServerPlayerProfile.KEY)
                .get());
    }
}
