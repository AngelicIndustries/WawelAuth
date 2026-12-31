package industries.angelic.wawelauth.core;

import java.util.ArrayList;
import java.util.List;

/** Exactly one mod installs the ping extension and the game-port protocol switch. */
final class NetworkMixins {

    private NetworkMixins() {}

    static List<String> select(List<String> base, boolean angelLib, boolean client) {
        if (angelLib) return base;
        List<String> result = new ArrayList<>(base);
        result.add("network.AccessorHandshake");
        result.add("network.MixinStatusHandshake");
        result.add("network.MixinStatusResponse");
        result.add("network.MixinStatusSerializer");
        // Crucible's patch decorates the second (Bukkit) reply itself.
        if (!base.contains(ServerPatchPlan.Hook.CRUCIBLE_STATUS.mixin)) result.add("network.MixinStatusServer");
        if (client) {
            result.add("network.MixinServerPinger");
            result.add("network.MixinClientStatus");
        } else {
            result.add("network.AccessorNetworkSystem");
            result.add("network.MixinGamePort");
        }
        return result;
    }
}
