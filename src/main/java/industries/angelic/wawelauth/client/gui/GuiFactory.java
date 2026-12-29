package industries.angelic.wawelauth.client.gui;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import net.minecraftforge.common.config.ConfigElement;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;

import com.gtnewhorizon.gtnhlib.config.ConfigException;
import com.gtnewhorizon.gtnhlib.config.ConfigurationManager;

import cpw.mods.fml.client.FMLClientHandler;
import cpw.mods.fml.client.IModGuiFactory;
import cpw.mods.fml.client.config.GuiConfig;
import cpw.mods.fml.client.config.IConfigElement;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;
import industries.angelic.wawelauth.Config;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.client.render.skinlayers.SkinLayersConfig;
import industries.angelic.wawelauth.wawelcore.config.ClientConfig;
import industries.angelic.wawelauth.wawelcore.config.JsonConfigIO;
import industries.angelic.wawelauth.wawelcore.config.LocalConfig;

@SuppressWarnings("unused")
public class GuiFactory implements IModGuiFactory {

    // Follow the same factory as the Mods screen, including Carbon's optional Forge override.
    static GuiScreen forAccountManager(GuiScreen parent) {
        try {
            ModContainer mod = Loader.instance()
                .getIndexedModList()
                .get(WawelAuth.MODID);
            IModGuiFactory factory = mod == null ? null
                : FMLClientHandler.instance()
                    .getGuiFactoryFor(mod);
            if (factory != null && !(factory instanceof GuiFactory)) {
                Class<? extends GuiScreen> type = factory.mainConfigGuiClass();
                if (type != null) return type.getConstructor(GuiScreen.class)
                    .newInstance(parent);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            WawelAuth.LOG.warn("Could not open the registered config screen", error);
        }
        return new ConfigGui(parent);
    }

    @Override
    public void initialize(Minecraft minecraftInstance) {}

    @Override
    public Class<? extends GuiScreen> mainConfigGuiClass() {
        return ConfigGui.class;
    }

    @Override
    public Set<RuntimeOptionCategoryElement> runtimeGuiCategories() {
        return null;
    }

    @Override
    public RuntimeOptionGuiHandler getHandlerFor(RuntimeOptionCategoryElement element) {
        return null;
    }

    /** Shared by the Forge screen and optional Carbon editor. Never parse local.json as a Forge file. */
    public static final class LocalSettings extends Configuration {

        private static final String LOCAL_CONFIG_FILE = "local.json";

        private static final String CAT_LOCAL = "local";

        private static final String KEY_DEBUG_MODE = "debugMode";
        private static final String KEY_USE_OS_CONFIG_DIR = "useOsConfigDir";

        public LocalSettings() {
            LocalConfig currentLocal = Config.local() != null ? Config.local() : new LocalConfig();
            LocalConfig defaultsLocal = new LocalConfig();

            Property debugMode = get(
                CAT_LOCAL,
                KEY_DEBUG_MODE,
                defaultsLocal.isDebugMode(),
                "Enable verbose WawelAuth debug logging on the client.");
            debugMode.setLanguageKey("wawelauth.configgui.local.debug");
            debugMode.set(currentLocal.isDebugMode());

            Property useOsConfigDir = get(
                CAT_LOCAL,
                KEY_USE_OS_CONFIG_DIR,
                defaultsLocal.isUseOsConfigDir(),
                "Store account data in an OS-specific shared config directory.");
            useOsConfigDir.setLanguageKey("wawelauth.configgui.local.shared");
            useOsConfigDir.set(currentLocal.isUseOsConfigDir());
            useOsConfigDir.setRequiresMcRestart(true);

            getCategory(CAT_LOCAL).setLanguageKey("wawelauth.configgui.local")
                .setComment("Local bootstrap settings (stored in local.json).");
            getCategory(CAT_LOCAL).setPropertyOrder(Arrays.asList(KEY_DEBUG_MODE, KEY_USE_OS_CONFIG_DIR));
        }

        @Override
        public File getConfigFile() {
            return new File(localConfigDir(), LOCAL_CONFIG_FILE);
        }

        @Override
        public void save() {
            WawelAuth.debug("Saving local config json");

            LocalConfig localConfig = Config.local() != null ? Config.local() : new LocalConfig();
            localConfig.setDebugMode(bool(CAT_LOCAL, KEY_DEBUG_MODE, localConfig.isDebugMode()));
            localConfig.setUseOsConfigDir(bool(CAT_LOCAL, KEY_USE_OS_CONFIG_DIR, localConfig.isUseOsConfigDir()));
            JsonConfigIO.save(getConfigFile(), localConfig);

            // Invalidate ClientConfig pattern caches after GTNHLib saves its configs
            ClientConfig.invalidatePatternCache();

            Config.reload();
            WawelAuth.proxy.onConfigReload();
        }

        private boolean bool(String category, String key, boolean defaultValue) {
            return get(category, key, defaultValue).getBoolean(defaultValue);
        }

        private static File localConfigDir() {
            File dir = Config.getLocalConfigDir();
            if (dir != null) {
                return dir;
            }
            dir = Config.getConfigDir();
            if (dir != null) {
                return dir;
            }
            return new File("config/wawelauth");
        }
    }

    public static final class ConfigGui extends GuiConfig {

        private final LocalSettings local;

        public ConfigGui(GuiScreen parent) {
            this(parent, new LocalSettings());
        }

        private ConfigGui(GuiScreen parent, LocalSettings local) {
            super(
                parent,
                elements(local),
                WawelAuth.MODID,
                WawelAuth.MODID,
                false,
                false,
                I18n.format("wawelauth.configgui.title"));
            this.local = local;
        }

        @Override
        public void initGui() {
            super.initGui();
            WawelAuth.debug("Initializing config gui");
        }

        @Override
        protected void actionPerformed(GuiButton button) {
            WawelAuth.debug("Config button id " + button.id + " pressed");
            super.actionPerformed(button);
            if (button.id == 2000) {
                local.save();
            }
        }

        @SuppressWarnings({ "rawtypes", "unchecked" })
        private static List<IConfigElement> elements(LocalSettings settings) {
            List<IConfigElement> rootElements = new ArrayList<>();
            rootElements.add(new ConfigElement(settings.getCategory(LocalSettings.CAT_LOCAL)));

            // Add GTNHLib-managed config elements for ClientConfig and the wearer's skin parts
            try {
                rootElements.addAll(ConfigurationManager.getConfigElements(ClientConfig.class, true));
                rootElements.addAll(ConfigurationManager.getConfigElements(SkinLayersConfig.class, true));
            } catch (ConfigException e) {
                WawelAuth.LOG.error("Failed to build GTNHLib config GUI elements", e);
            }

            return rootElements;
        }
    }
}
