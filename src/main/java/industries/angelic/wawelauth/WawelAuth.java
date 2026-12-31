package industries.angelic.wawelauth;

import java.util.Map;

import org.apache.logging.log4j.Logger;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerAboutToStartEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;
import cpw.mods.fml.common.network.NetworkCheckHandler;
import cpw.mods.fml.relauncher.Side;
import industries.angelic.wawelauth.test.SqliteSmokeTest;
import industries.angelic.wawelauth.wawelcore.WawelCore;
import industries.angelic.wawelauth.wawelcore.config.LocalConfig;

@Mod(
    modid = WawelAuth.MODID,
    version = Tags.VERSION,
    name = WawelAuth.MODNAME,
    acceptedMinecraftVersions = "[1.7.10]",
    acceptableRemoteVersions = "*",
    dependencies = "required-after:gtnhlib;after:angellib",
    guiFactory = "industries.angelic.wawelauth.client.gui.GuiFactory",
    customProperties = { @Mod.CustomProperty(k = "license", v = "LGPLv3"),
        @Mod.CustomProperty(k = "issueTrackerUrl", v = "https://github.com/AngelicIndustries/WawelAuth/issues"),
        @Mod.CustomProperty(k = "iconFile", v = "assets/wawelauth/Logo_Dragon_Outline.png"),
        @Mod.CustomProperty(k = "backgroundFile", v = "assets/wawelauth/background.png") })
public class WawelAuth {

    public static final String MODID = WawelCore.ID;
    public static final String MODNAME = WawelCore.NAME;
    public static final String MODGROUP = "industries.angelic";
    public static final Logger LOG = WawelCore.LOG;

    private static boolean DEBUG_MODE;

    @SidedProxy(
        clientSide = MODGROUP + "." + MODID + ".ClientProxy",
        serverSide = MODGROUP + "." + MODID + ".CommonProxy")
    public static CommonProxy proxy;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        String debugVar = System.getenv("MCMODDING_DEBUG_MODE");
        DEBUG_MODE = debugVar != null;
        LOG.info("MCMODDING_DEBUG_MODE env var: {}", DEBUG_MODE);

        proxy.preInit(event);

        // SQLite smoke test
        if (isDebugMode()) {
            SqliteSmokeTest.run(event.getModConfigurationDirectory());
        }

        LocalConfig local = Config.local();
        boolean configuredDebug = local != null && local.isDebugMode();
        LOG.info("debugMode config option (local): {}", configuredDebug);
        LOG.info("isDebugMode: {}", isDebugMode());
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        proxy.init(event);
    }

    @Mod.EventHandler
    public void postInit(FMLPostInitializationEvent event) {
        proxy.postInit(event);
    }

    @Mod.EventHandler
    public void serverAboutToStart(FMLServerAboutToStartEvent event) {
        proxy.serverAboutToStart(event);
    }

    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        proxy.serverStarting(event);
    }

    @Mod.EventHandler
    public void serverStopping(FMLServerStoppingEvent event) {
        proxy.serverStopping(event);
    }

    /**
     * Accepts any remote, as acceptableRemoteVersions = "*" does. On the client this is also where the server's WA
     * version becomes known, which decides how an older server stores skin parts.
     * <p>
     * FML also calls this during mod construction to test vanilla acceptance, before the proxy is injected. It must
     * never throw: FML treats an exception as a refusal.
     */
    @NetworkCheckHandler
    public boolean checkRemote(Map<String, String> remoteMods, Side remoteSide) {
        if (remoteSide == Side.SERVER && remoteMods != null && proxy != null) {
            proxy.onServerModList(remoteMods.get(MODID));
        }
        return true;
    }

    public static boolean isDebugMode() {
        LocalConfig local = Config.local();
        boolean configuredDebug = local != null && local.isDebugMode();
        return DEBUG_MODE || configuredDebug;
    }

    public static void debug(String message) {
        if (isDebugMode()) {
            LOG.info("DEBUG: {}", message);
        }
    }
}
