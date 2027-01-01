package industries.angelic.wawelauth.wawelnet;

import java.util.function.Supplier;

import net.minecraft.network.NetworkManager;
import net.minecraft.network.ServerStatusResponse;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.StartupQuery;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.compat.angellib.AngelLibBridge;
import industries.angelic.wawelauth.wawelcore.config.ServerConfig;
import io.netty.util.AttributeKey;

/** Lifecycle and wire compatibility for the 1.7.10 game port, including integrated servers. */
public final class GameNetwork {

    public static final String ENVELOPE = "angellib";
    public static final int STATUS_PORT = 0;
    public static final AttributeKey<Boolean> MARKED = new AttributeKey<>("wawelauth:status");
    private static volatile Supplier<JsonObject> advertisement;
    private static volatile ServerConfig.Http http;
    private static boolean angelLib;

    private GameNetwork() {}

    public interface StatusData {

        JsonElement wawelauth$getPayload();

        void wawelauth$setPayload(JsonElement payload);
    }

    public static void initialize() {
        angelLib = Loader.isModLoaded("angellib");
        boolean ownsStatus = StatusData.class.isAssignableFrom(ServerStatusResponse.class);
        if (angelLib == ownsStatus) {
            throw new IllegalStateException("WA status hooks do not match the installed AngelLib mod");
        }
        WawelAuth.LOG.info("Game port network hooks provided by {}", angelLib ? "AngelLib" : "Wawel Auth");
    }

    public static boolean usesAngelLib() {
        return angelLib;
    }

    public static void confirmRegeneration(String message) {
        if (!confirmStartupQuery(message)) {
            WawelAuth.LOG.error("WawelAuth HTTPS certificate regeneration was cancelled. Aborting server startup.");
            StartupQuery.abort();
        }
    }

    private static boolean confirmStartupQuery(String message) {
        String queryResult = System.getProperty("fml.queryResult");
        if (queryResult != null) {
            WawelAuth.LOG.info(
                "Using fml.queryResult={} to answer WawelAuth HTTPS certificate regeneration prompt.",
                queryResult);
            if ("confirm".equalsIgnoreCase(queryResult)) {
                return true;
            }
            if ("cancel".equalsIgnoreCase(queryResult)) {
                return false;
            }
            WawelAuth.LOG.warn("Invalid fml.queryResult value '{}'; expected confirm or cancel.", queryResult);
        }
        return StartupQuery.confirm(message);
    }

    public static void startHttp(ServerConfig.Http config) {
        if (angelLib) AngelLibBridge.installHttp(config);
        else http = config;
    }

    public static ServerConfig.Http standaloneHttp() {
        return http;
    }

    public static void stopHttp() {
        http = null;
    }

    public static synchronized void advertise(Supplier<JsonObject> payload) {
        if (advertisement != null) return;
        if (angelLib) AngelLibBridge.registerPing(payload);
        advertisement = payload;
    }

    public static ServerStatusResponse reply(NetworkManager manager, ServerStatusResponse original) {
        if (angelLib) {
            AngelLibBridge.decorateBukkitReply(manager, original);
            return original;
        }
        Supplier<JsonObject> source = advertisement;
        if (source == null || !Boolean.TRUE.equals(
            manager.channel()
                .attr(MARKED)
                .get()))
            return original;
        JsonObject payload = source.get();
        if (payload == null) return original;

        // Minecraft reuses one status object. Give this packet its own copy until Netty serializes it.
        ServerStatusResponse copy = new ServerStatusResponse();
        copy.func_151315_a(original.func_151317_a());
        copy.func_151319_a(original.func_151318_b());
        copy.func_151321_a(original.func_151322_c());
        copy.func_151320_a(original.func_151316_d());
        ((StatusData) copy).wawelauth$setPayload(payload);
        return copy;
    }
}
