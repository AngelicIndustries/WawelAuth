package industries.angelic.wawelauth.mc1201.client;

import java.util.function.Consumer;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.Connection;

/** Both loaders attach the same controls and draw the same overlays in the same order. */
final class ClientEvents {
    static void init(Screen screen, Consumer<Button> add) {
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
