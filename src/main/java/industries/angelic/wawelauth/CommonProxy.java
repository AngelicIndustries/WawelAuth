package industries.angelic.wawelauth;

import java.io.File;

import net.minecraft.server.MinecraftServer;

import com.gtnewhorizon.gtnhlib.config.ConfigException;
import com.gtnewhorizon.gtnhlib.config.ConfigurationManager;

import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerAboutToStartEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;
import industries.angelic.angellib.services.http.HttpPortUnification;
import industries.angelic.wawelauth.client.render.skinlayers.SkinLayersConfig;
import industries.angelic.wawelauth.common.ServerTaskScheduler;
import industries.angelic.wawelauth.compat.HqmLegacyNames;
import industries.angelic.wawelauth.core.ServerPatches;
import industries.angelic.wawelauth.packet.PacketHandler;
import industries.angelic.wawelauth.wawelcore.config.ClientConfig;
import industries.angelic.wawelauth.wawelcore.config.ServerConfig;
import industries.angelic.wawelauth.wawelcore.skin.SkinPartsServerHandler;
import industries.angelic.wawelauth.wawelnet.HttpRequestHandler;
import industries.angelic.wawelauth.wawelnet.HttpsContextProvider;
import industries.angelic.wawelauth.wawelserver.AssignedNameSupport;
import industries.angelic.wawelauth.wawelserver.CommandWawelAuth;
import industries.angelic.wawelauth.wawelserver.JoinedPlayerProviders;
import industries.angelic.wawelauth.wawelserver.ProxyBackend;
import industries.angelic.wawelauth.wawelserver.ServerStartup;
import industries.angelic.wawelauth.wawelserver.WawelPingServerHooks;
import industries.angelic.wawelauth.wawelserver.WawelServer;

public class CommonProxy {

    public void preInit(FMLPreInitializationEvent event) {
        if (event.getSide()
            .isServer()) ServerPatches.requireStartupGuard();
        Config.loadAll(event.getModConfigurationDirectory());

        try {
            ConfigurationManager.registerConfig(ClientConfig.class);
            ConfigurationManager.registerConfig(SkinLayersConfig.class);
        } catch (ConfigException e) {
            throw new RuntimeException(e);
        }

        PacketHandler.init();
        AssignedNameSupport.register(event.getSide());
        ServerTaskScheduler.register();
        SkinPartsServerHandler.register();
        JoinedPlayerProviders.register();
        WawelAuth.LOG.info("I am Wawel Auth at version {}", Tags.VERSION);
    }

    public void init(FMLInitializationEvent event) {}

    public void postInit(FMLPostInitializationEvent event) {}

    public void serverAboutToStart(FMLServerAboutToStartEvent event) {
        MinecraftServer server = event.getServer();
        if (server.isSinglePlayer()) {
            return;
        }

        ServerConfig config = Config.server();
        if (ServerStartup.refused() || config == null) {
            return;
        }
        try {
            ServerPatches.verify(config.isWawelAuthEnabled() || ServerPatches.PROXY_BACKEND);
            ProxyBackend.start(server, config.isWawelAuthEnabled());
        } catch (IllegalStateException e) {
            WawelAuth.LOG.error("Unable to apply the required dedicated server patches", e);
            ServerStartup.refuse();
            return;
        }
        if (ServerPatches.PROXY_BACKEND) return;
        if (!config.isWawelAuthEnabled()) {
            WawelAuth.LOG.info(
                "Wawel Auth's server module is off, so players log in as on a vanilla server. To host accounts, set wawelAuthEnabled and publicBaseUrl in {}",
                Config.serverConfigFile());
            return;
        }

        ServerConfig.Http httpConfig = config.getHttp();
        HttpPortUnification.setRequestHandler(
            HttpRequestHandler::new,
            httpConfig.getReadTimeoutSeconds(),
            httpConfig.getMaxContentLengthBytes());

        if (config.hasAbsoluteLikeApiRoot()) {
            failAbsoluteApiRootStartup(config);
            return;
        }

        if (config.getEffectiveApiRoot() == null) {
            if (allowMissingPublicBaseUrlInCi()) {
                logMissingPublicBaseUrlCiBypass(config);
                return;
            }
            failMissingPublicBaseUrlStartup(config);
            return;
        }

        if (!server.isServerInOnlineMode()) {
            failOfflineModeStartup();
            return;
        }

        if (httpConfig.isHttpsEnabled()) {
            HttpsContextProvider.prepareForStartup();
            HttpPortUnification
                .setHttpsSupport(HttpsContextProvider::newServerEngine, httpConfig.getTlsHandshakeTimeoutSeconds());
        }
    }

    public void serverStarting(FMLServerStartingEvent event) {
        if (ServerStartup.refused()) return;
        if (event.getServer()
            .isSinglePlayer()) {
            return;
        }

        if (Config.server() != null && Config.server()
            .isWawelAuthEnabled()) {
            if (!event.getServer()
                .isServerInOnlineMode()) {
                return;
            }

            WawelPingServerHooks.register();
            File stateDir = new File(Config.getConfigDir(), "data");
            File world = event.getServer().worldServers[0].getSaveHandler()
                .getWorldDirectory();
            WawelServer.start(
                stateDir,
                world,
                event.getServer()
                    .getFile("."));
            HttpsContextProvider.startMonitoring();
            event.registerServerCommand(new CommandWawelAuth());
        }
    }

    public void serverStopping(FMLServerStoppingEvent event) {
        ProxyBackend.stop();
        HqmLegacyNames.clear();
        ServerTaskScheduler.clear();
        HttpsContextProvider.shutdown();
        WawelServer.stop();
    }

    public void onConfigReload() {}

    /** The server's WA version from the FML handshake, null if it has none. Client only. */
    public void onServerModList(String wawelVersion) {}

    private void failAbsoluteApiRootStartup(ServerConfig config) {
        WawelAuth.LOG.error("============================================================");
        WawelAuth.LOG.error("Wawel Auth server module cannot start with an absolute apiRoot.");
        WawelAuth.LOG.error("apiRoot is now a relative path, but server.json currently has:");
        WawelAuth.LOG.error("  apiRoot={}", config.getApiRoot());
        WawelAuth.LOG.error("Required fix:");
        WawelAuth.LOG.error("  1. Move the base URL into publicBaseUrl");
        WawelAuth.LOG.error("  2. Set apiRoot to a relative path like auth");
        WawelAuth.LOG.error("Example:");
        WawelAuth.LOG.error("  \"publicBaseUrl\": \"auth.example.com:25565\"");
        WawelAuth.LOG.error("  \"apiRoot\": \"auth\"");
        WawelAuth.LOG.error("============================================================");
        ServerStartup.refuse();
    }

    private void failMissingPublicBaseUrlStartup(ServerConfig config) {
        WawelAuth.LOG.error("============================================================");
        WawelAuth.LOG.error("Wawel Auth server module cannot start without publicBaseUrl.");
        WawelAuth.LOG.error("publicBaseUrl is required to build the public auth API root,");
        WawelAuth.LOG.error("texture URLs, and authlib-injector metadata.");
        WawelAuth.LOG.error("Current server.json values:");
        WawelAuth.LOG.error(
            "  publicBaseUrl={}",
            config.getPublicBaseUrl()
                .isEmpty() ? "<empty>" : config.getPublicBaseUrl());
        WawelAuth.LOG.error(
            "  apiRoot={}",
            config.getApiRoot()
                .isEmpty() ? "<root>" : config.getApiRoot());
        WawelAuth.LOG.error("Required fix:");
        WawelAuth.LOG.error("  1. Set publicBaseUrl in server.json");
        WawelAuth.LOG.error("  2. Leave apiRoot as a relative path like auth");
        WawelAuth.LOG.error("Example:");
        WawelAuth.LOG.error("  \"publicBaseUrl\": \"auth.example.com:25565\"");
        WawelAuth.LOG.error("  \"apiRoot\": \"auth\"");
        WawelAuth.LOG.error("This would publish the API at:");
        WawelAuth.LOG.error("  http://auth.example.com:25565/auth");
        WawelAuth.LOG.error("============================================================");
        ServerStartup.refuse();
    }

    private void logMissingPublicBaseUrlCiBypass(ServerConfig config) {
        WawelAuth.LOG.warn("============================================================");
        WawelAuth.LOG.warn("Wawel Auth CI mode detected; skipping publicBaseUrl startup hard-stop.");
        WawelAuth.LOG.warn("publicBaseUrl is still required for real dedicated-server deployments.");
        WawelAuth.LOG.warn("Current server.json values:");
        WawelAuth.LOG.warn(
            "  publicBaseUrl={}",
            config.getPublicBaseUrl()
                .isEmpty() ? "<empty>" : config.getPublicBaseUrl());
        WawelAuth.LOG.warn(
            "  apiRoot={}",
            config.getApiRoot()
                .isEmpty() ? "<root>" : config.getApiRoot());
        WawelAuth.LOG.warn("This bypass exists only for CI smoke tests. Configure publicBaseUrl for real use.");
        WawelAuth.LOG.warn("============================================================");
    }

    private boolean allowMissingPublicBaseUrlInCi() {
        return isTruthyEnv("WAWELAUTH_CI") || isTruthyEnv("GITHUB_ACTIONS") || isTruthyEnv("CI");
    }

    private boolean isTruthyEnv(String name) {
        String value = System.getenv(name);
        if (value == null) {
            return false;
        }
        String normalized = value.trim();
        return "1".equals(normalized) || "true".equalsIgnoreCase(normalized)
            || "yes".equalsIgnoreCase(normalized)
            || "on".equalsIgnoreCase(normalized);
    }

    private void failOfflineModeStartup() {
        WawelAuth.LOG.error("============================================================");
        WawelAuth.LOG.error("Wawel Auth server module cannot start in offline mode.");
        WawelAuth.LOG.error("Startup is being aborted because Wawel Auth is enabled, but");
        WawelAuth.LOG.error("server.properties currently has:");
        WawelAuth.LOG.error("  online-mode=false");
        WawelAuth.LOG.error("Required fix:");
        WawelAuth.LOG.error("  1. Open server.properties");
        WawelAuth.LOG.error("  2. Set online-mode=true");
        WawelAuth.LOG.error("  3. Restart the server");
        WawelAuth.LOG.error("Wawel Auth depends on Mojang/Session verification being enabled.");
        WawelAuth.LOG.error("============================================================");
        ServerStartup.refuse();
    }
}
