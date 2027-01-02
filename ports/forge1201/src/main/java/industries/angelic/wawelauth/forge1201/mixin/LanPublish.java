package industries.angelic.wawelauth.forge1201.mixin;

import industries.angelic.wawelauth.client.picker.AccountPicker.Row;
import industries.angelic.wawelauth.mc1201.ServerRuntime;
import industries.angelic.wawelauth.forge1201.client.E4mcRelay;
import industries.angelic.wawelauth.forge1201.client.LanControl;
import industries.angelic.wawelauth.forge1201.client.WorldAccounts;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.client.server.LanServerPinger;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.GameType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Covers both Open to LAN and /publish. Install the world's policy before the listener opens. */
@Mixin(value = IntegratedServer.class, remap = false)
abstract class LanPublish implements LanControl.Publication, WorldAccounts.Owner {
    @Shadow(aliases = "f_120017_") private int publishedPort;
    @Shadow(aliases = "f_174966_") private GameType publishedGameType;
    @Shadow(aliases = "f_120018_") private LanServerPinger lanPinger;

    @Unique private Row wawelauth$owner;
    @Override public void wawelauth$owner(Row row) { wawelauth$owner = row; }
    @Override public Row wawelauth$owner() { return wawelauth$owner; }

    @Unique private boolean wawelauth$previousCheats;
    @Unique private boolean wawelauth$opening;
    @Unique private boolean wawelauth$portClosed;

    @Inject(method = {"publishServer", "m_7386_"}, at = @At("HEAD"), cancellable = true, allow = 1)
    private void wawelauth$prepare(CallbackInfoReturnable<Boolean> ci) {
        var server = (IntegratedServer) (Object) this;
        if (server.isPublished() || !WorldAccounts.prepareLan(server)) {
            ci.setReturnValue(false);
            return;
        }
        wawelauth$previousCheats = server.getPlayerList().isAllowCheatsForAllPlayers();
        wawelauth$portClosed = false;
        wawelauth$opening = true;
    }

    @Inject(method = {"publishServer", "m_7386_"}, at = @At("RETURN"))
    private void wawelauth$result(CallbackInfoReturnable<Boolean> ci) {
        if (wawelauth$opening && !ci.getReturnValueZ()) {
            // Vanilla can fail to create the multicast socket after binding the TCP listener.
            if (publishedPort < 0) ServerRuntime.closeDirectory();
            else ((IntegratedServer) (Object) this).execute(this::wawelauth$stop);
        }
        wawelauth$opening = false;
    }

    @Override public void wawelauth$gameMode(GameType mode) {
        publishedGameType = mode;
    }

    @Override public boolean wawelauth$stop() {
        var server = (IntegratedServer) (Object) this;
        var network = server.getConnection();
        if (publishedPort < 0) return false;
        if (!wawelauth$portClosed && !((LanControl.Listener) network).wawelauth$closePort(publishedPort)) return false;
        wawelauth$portClosed = true;
        if (lanPinger != null) {
            lanPinger.interrupt();
            lanPinger = null;
        }

        var reason = Component.translatableWithFallback("wawelauth.gui.lan.closed", "The host closed the LAN world.");
        // Include pending logins. The host uses a separate in-memory connection.
        for (var connection : network.getConnections().toArray(Connection[]::new)) {
            if (!connection.isConnected() || connection.isMemoryConnection()) continue;
            if (connection.getPacketListener() instanceof ServerGamePacketListenerImpl player) player.disconnect(reason);
            else connection.disconnect(reason);
        }
        // Send the guest disconnect before closing QUIC. Keep the policy and retry button if stop fails.
        if (!E4mcRelay.stop()) return false;
        publishedGameType = null;
        publishedPort = -1;
        LanControl.setCheats(server, wawelauth$previousCheats);
        ServerRuntime.closeDirectory();
        return true;
    }
}
