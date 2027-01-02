package industries.angelic.wawelauth.mc1201.client;

import com.mojang.authlib.properties.PropertyMap;
import com.mojang.blaze3d.systems.RenderSystem;
import industries.angelic.wawelauth.mc1201.ServerPlatform;
import industries.angelic.wawelauth.mc1201.TextureUpdate;
import industries.angelic.wawelauth.wawelclient.ClientSettings;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.lwjgl.opengl.GL11;

public final class ClientLoader implements ClientModInitializer {
    @Override public void onInitializeClient() {
        ClientAccounts.setup(FabricLoader.getInstance().getConfigDir());
        ScreenEvents.AFTER_INIT.register((game, screen, width, height) -> {
            ClientEvents.init(screen, button -> Screens.getButtons(screen).add(button));
            ScreenEvents.remove(screen).register(ClientEvents::close);
            ScreenEvents.afterRender(screen).register((s, g, x, y, tick) -> ClientEvents.render(s, g, x, y));
            ScreenMouseEvents.allowMouseClick(screen).register((s, x, y, button) -> !ClientEvents.click(s, x, y, button));
            ScreenKeyboardEvents.allowKeyPress(screen).register((s, key, scan, mods) -> !ServerDropScreen.paste(s, key));
        });
        KeyBindingHelper.registerKeyBinding(ClientEvents.OPEN_MANAGER);
        ClientTickEvents.END_CLIENT_TICK.register(ClientEvents::tick);
        HudRenderCallback.EVENT.register((graphics, tick) -> ToastRenderer.hud(graphics));
        ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> !PluginControls.system(message, overlay));
        ClientPlayConnectionEvents.JOIN.register((handler, sender, game) -> PluginControls.login(handler));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, game) -> ClientEvents.disconnect(handler.getConnection()));
        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            ServerPlatform.starting(server);
            WorldAccounts.starting(server);
        });
        ClientPlayNetworking.registerGlobalReceiver(ServerPlatform.TEXTURES, (game, handler, data, response) -> {
            if (data.readVarInt() != 0) return;
            var update = TextureUpdate.decode(data);
            game.execute(() -> PlayerTextures.refresh(handler.getConnection(), update.id(), update.property()));
        });
    }

    static final boolean NATIVE_LAYERS = false;

    // setScreen would remove the parent and discard its unfinished form.
    static void push(Minecraft game, Screen popup) {
        game.screen = popup;
        popup.init(game, game.getWindow().getGuiScaledWidth(), game.getWindow().getGuiScaledHeight());
    }

    static void backdrop(Screen owner, GuiGraphics graphics, float tick) {
        owner.render(graphics, -1, -1, tick);
        graphics.flush();
        // Preserve the color underneath but never let the 3D preview occlude a modal.
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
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
