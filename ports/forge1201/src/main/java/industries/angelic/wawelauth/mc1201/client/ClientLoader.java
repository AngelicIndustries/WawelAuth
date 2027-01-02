package industries.angelic.wawelauth.mc1201.client;

import com.mojang.authlib.properties.PropertyMap;
import industries.angelic.wawelauth.wawelclient.ClientSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.client.ConfigScreenHandler.ConfigScreenFactory;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.loading.FMLPaths;

@Mod.EventBusSubscriber(modid = "wawelauth", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ClientLoader {
    static final boolean NATIVE_LAYERS = true;

    static void push(Minecraft game, Screen popup) { game.pushGuiLayer(popup); }
    static void pop(Minecraft game, Screen owner) { game.popGuiLayer(); }
    static void backdrop(Screen owner, GuiGraphics graphics, float tick) { /* Drawn by Forge. */ }

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        ClientAccounts.setup(FMLPaths.CONFIGDIR.get());
    }

    @SubscribeEvent
    public static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(ClientEvents.OPEN_MANAGER);
    }

    public static void profile(User user, PropertyMap properties) {
        user.setProperties(properties);
    }

    static String version() {
        return ModList.get().getModContainerById("wawelauth").orElseThrow().getModInfo().getVersion().toString();
    }

    static boolean loaded(String id) { return ModList.get().isLoaded(id); }

    static void settings(ClientSettings settings) {
        ModList.get().getModContainerById("wawelauth").orElseThrow().registerExtensionPoint(ConfigScreenFactory.class,
            () -> new ConfigScreenFactory(parent -> new SettingsScreen(parent, settings)));
    }

    static Runnable openSettings(Screen parent) {
        var factory = ModList.get().getModContainerById("wawelauth")
            .flatMap(mod -> ConfigScreenHandler.getScreenFactoryFor(mod.getModInfo()));
        return factory.<Runnable>map(open -> () ->
            PopupScreen.showOver(parent, open.apply(Minecraft.getInstance(), parent))).orElse(null);
    }
}
