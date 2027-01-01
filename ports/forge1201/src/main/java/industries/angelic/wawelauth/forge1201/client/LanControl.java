package industries.angelic.wawelauth.forge1201.client;

import net.minecraft.client.server.IntegratedServer;
import net.minecraft.world.level.GameType;

/** Operations on a published integrated server. Run them on its server thread. */
public final class LanControl {
    private LanControl() {}

    public interface Publication {
        void wawelauth$gameMode(GameType mode);
        boolean wawelauth$stop();
    }

    public interface Listener {
        boolean wawelauth$closePort(int port);
    }

    public static void setCheats(IntegratedServer server, boolean enabled) {
        var players = server.getPlayerList();
        if (enabled == players.isAllowCheatsForAllPlayers()) return;
        players.setAllowCheatsForAllPlayers(enabled);
        players.getPlayers().forEach(players::sendPlayerPermissionLevel);
    }
}
