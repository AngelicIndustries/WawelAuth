package industries.angelic.wawelauth;

import java.io.File;

import net.minecraftforge.common.MinecraftForge;

import cpw.mods.fml.client.event.ConfigChangedEvent;
import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLInterModComms;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import industries.angelic.angellib.util.drop.GuiTransitionScheduler;
import industries.angelic.wawelauth.client.WindowDropHandler;
import industries.angelic.wawelauth.client.gui.AccountToast;
import industries.angelic.wawelauth.client.gui.GuiFactory;
import industries.angelic.wawelauth.client.gui.GuiSkinCustomizationHandler;
import industries.angelic.wawelauth.client.gui.PluginLoginControls;
import industries.angelic.wawelauth.client.gui.WawelAuthKeybind;
import industries.angelic.wawelauth.client.gui.WawelAuthTooltipStyle;
import industries.angelic.wawelauth.client.render.SkinResolverClientHandler;
import industries.angelic.wawelauth.client.render.animatedcape.AnimatedCapeClientHandler;
import industries.angelic.wawelauth.client.skin.SkinSnapshots;
import industries.angelic.wawelauth.client.skin.sync.ClientSkinSync;
import industries.angelic.wawelauth.compat.ssb.SsbSlim;
import industries.angelic.wawelauth.wawelclient.ClientStartupExtensions;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.WawelPingClientHooks;
import industries.angelic.wawelauth.wawelclient.lan.LanHost;
import industries.angelic.wawelauth.wawelclient.lan.LanWorld;
import industries.angelic.wawelauth.wawelcore.config.ClientConfig;
import industries.angelic.wawelauth.wawelcore.config.LocalConfig;

public class ClientProxy extends CommonProxy {

    @Override
    public void preInit(FMLPreInitializationEvent event) {
        super.preInit(event);
        FMLCommonHandler.instance()
            .bus()
            .register(this);
        ClientStartupExtensions.preInit();
    }

    @Override
    public void init(FMLInitializationEvent event) {
        super.init(event);
        if (Loader.isModLoaded("carbonconfig") && Loader.isModLoaded("adventuraarcanacore")) {
            FMLInterModComms.sendMessage(
                "adventuraarcanacore",
                "carbonPage.wawelauth.configgui.local",
                GuiFactory.LocalSettings.class.getName());
        }

        // Resolve client data directory
        File dataDir;
        LocalConfig local = Config.local();
        if (local != null && local.isUseOsConfigDir()) {
            dataDir = Config.getDataConfigDir();
        } else {
            dataDir = new File(Config.getConfigDir(), "client");
        }

        // WawelClient persists for the entire game session.
        // JVM shutdown hook handles cleanup: we must NOT stop here because
        // init() only runs once and won't re-run after leaving singleplayer.
        WawelClient.start(dataDir);
        WawelPingClientHooks.register();
        LanHost.registerPingHandler();
        LanWorld.register();
        GuiTransitionScheduler.register();
        AnimatedCapeClientHandler.register();
        SkinResolverClientHandler.register();
        ClientSkinSync.register();
        SkinSnapshots.register();
        SsbSlim.register();
        WawelAuthTooltipStyle.register();

        // Window drag-and-drop detection (lwjgl3ify check is inside AngelLib)
        WindowDropHandler.register();

        // Register keybind for account manager
        WawelAuthKeybind keybind = new WawelAuthKeybind();
        ClientRegistry.registerKeyBinding(keybind.getKeyBinding());
        FMLCommonHandler.instance()
            .bus()
            .register(keybind);
        FMLCommonHandler.instance()
            .bus()
            .register(new AccountToast.Renderer());

    }

    @Override
    public void postInit(FMLPostInitializationEvent event) {
        MinecraftForge.EVENT_BUS.register(new GuiSkinCustomizationHandler());
        PluginLoginControls pluginLogin = new PluginLoginControls();
        MinecraftForge.EVENT_BUS.register(pluginLogin);
        FMLCommonHandler.instance()
            .bus()
            .register(pluginLogin);
    }

    @Override
    public void onServerModList(String wawelVersion) {
        ClientSkinSync.onServerModList(wawelVersion);
    }

    @Override
    public void onConfigReload() {
        super.onConfigReload();
    }

    // Generic Forge editors only change the client settings, not the local account files.
    @SubscribeEvent
    public void onConfigChanged(ConfigChangedEvent.PostConfigChangedEvent event) {
        if (!WawelAuth.MODID.equals(event.modID) || event.configID != null) return;
        ClientConfig.invalidatePatternCache();
        onConfigReload();
    }
}
