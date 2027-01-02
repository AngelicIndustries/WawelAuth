package industries.angelic.wawelauth.mc1201.client;

import java.util.function.Consumer;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.network.Connection;

/** Both loaders attach the same controls and draw the same overlays in the same order. */
final class ClientEvents {
    static final KeyMapping OPEN_MANAGER = new KeyMapping("wawelauth.key.accountmanager",
        InputConstants.UNKNOWN.getValue(), "wawelauth.configgui.title");

    private static boolean started;

    static void tick(Minecraft game) {
        if (!started && !ClientAccounts.unavailable()) {
            started = true;
            ClientAccounts.store().start();
        }
        PluginControls.tick();
        // Consume queued presses even when a prompt just opened, so they cannot fire on dismissal.
        while (OPEN_MANAGER.consumeClick()) {
            if (game.player != null && game.screen == null && game.getOverlay() == null && !ClientAccounts.unavailable())
                game.setScreen(new ManagerScreen(null, null));
        }
    }

    static void init(Screen screen, Consumer<Button> add) {
        if (screen instanceof JoinMultiplayerScreen && !ClientAccounts.unavailable()) {
            ClientAccounts.store().refreshBindings();
        }
        ManagerScreen.addManagerButton(screen, add);
        WorldAccounts.init(screen, add);
        LanAccessScreen.addButton(screen, add);
        ManageLanScreen.pause(screen, add);
        PluginControls.pause(screen, add);
        ServerDropScreen.hint(screen);
    }

    static void render(Screen screen, GuiGraphics graphics, int x, int y) {
        ServerIndicator.afterList(screen, graphics, x, y);
        ToastRenderer.screen(screen, graphics, x, y);
    }

    static boolean click(Screen screen, double x, double y, int button) {
        return ToastRenderer.click(screen, x, y, button) || ServerDropScreen.showHint(screen, x, y, button);
    }

    static void close(Screen screen) {
        ServerIndicator.close(screen);
        WorldAccounts.close(screen);
    }

    static void disconnect(Connection connection) {
        PluginControls.logout(connection);
        PlayerTextures.disconnect();
    }
}
