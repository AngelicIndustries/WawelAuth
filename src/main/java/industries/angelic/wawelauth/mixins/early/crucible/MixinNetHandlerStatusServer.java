package industries.angelic.wawelauth.mixins.early.crucible;

import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.ServerStatusResponse;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.NetHandlerStatusServer;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;

import industries.angelic.angellib.mixininterfaces.INetworkManager;
import industries.angelic.angellib.services.S00PacketServerInfoModifyService;
import industries.angelic.wawelauth.core.ServerPatchPlan;
import industries.angelic.wawelauth.core.ServerPatches;
import io.netty.util.concurrent.GenericFutureListener;

/** Dev-286 sends vanilla replies before the Bukkit event and a second pair after it. */
@Mixin(NetHandlerStatusServer.class)
public abstract class MixinNetHandlerStatusServer implements ServerPatchPlan.Status {

    @Shadow
    @Final
    private NetworkManager field_147313_b;

    @Shadow
    @Final
    private MinecraftServer field_147314_a;

    @Redirect(
        method = { "processServerQuery", "processPing" },
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/network/NetworkManager;scheduleOutboundPacket(Lnet/minecraft/network/Packet;[Lio/netty/util/concurrent/GenericFutureListener;)V",
            ordinal = 0),
        require = 2,
        allow = 2)
    private void wawelauth$omitFirstReply(NetworkManager manager, Packet packet, GenericFutureListener<?>[] listeners) {
        // Keep the later status with Bukkit's MOTD and the pong with its close listener.
    }

    @ModifyArg(
        method = "processServerQuery",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/network/status/server/S00PacketServerInfo;<init>(Lnet/minecraft/network/ServerStatusResponse;)V",
            ordinal = 1),
        index = 0,
        require = 1,
        allow = 1)
    private ServerStatusResponse wawelauth$advertise(ServerStatusResponse response) {
        ServerPatches.executed(ServerPatchPlan.Hook.CRUCIBLE_STATUS);
        // Bukkit recreates the counts without the vanilla hover sample. Reuse only what the server chose to publish.
        ServerStatusResponse.PlayerCountData source = field_147314_a.func_147134_at()
            .func_151318_b();
        ServerStatusResponse.PlayerCountData target = response.func_151318_b();
        if (source != null && target != null && target.func_151331_c() == null && source.func_151331_c() != null) {
            target.func_151330_a(
                source.func_151331_c()
                    .clone());
        }
        if (((INetworkManager) field_147313_b).isAngelClient()) {
            S00PacketServerInfoModifyService.modify(response, true);
        }
        return response;
    }
}
