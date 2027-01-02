package industries.angelic.wawelauth.mc1201.client;

import com.mojang.authlib.properties.PropertyMap;
import industries.angelic.wawelauth.wawelclient.ClientSettings;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.screens.Screen;

public final class ClientLoader {
    static final boolean NATIVE_LAYERS = false;

    // setScreen would remove the parent and discard its unfinished form.
    static void push(Minecraft game, Screen popup) {
        game.screen = popup;
        popup.init(game, game.getWindow().getGuiScaledWidth(), game.getWindow().getGuiScaledHeight());
    }

    static void pop(Minecraft game, Screen owner) {
        game.screen.removed();
        game.screen = owner;
    }

    private static ClientSettings settings;

    public static void profile(User user, PropertyMap properties) {
        // Vanilla reads properties from the live connection in PlayingAccount.
    }

    static String version() {
        return FabricLoader.getInstance().getModContainer("wawelauth").orElseThrow()
            .getMetadata().getVersion().getFriendlyString();
    }

    static boolean loaded(String id) { return FabricLoader.getInstance().isModLoaded(id); }

    static void settings(ClientSettings value) { settings = value; }

    static Runnable openSettings(Screen parent) {
        return settings == null ? null : () -> PopupScreen.showOver(parent, new SettingsScreen(parent, settings));
    }
}
