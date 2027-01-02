package industries.angelic.wawelauth.mc1201.client;

import java.nio.file.Path;
import java.util.List;

import industries.angelic.wawelauth.client.gui.ServerDropPopup;
import industries.angelic.wawelauth.client.gui.ServerLink;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

public final class ServerDropScreen extends SharedPopupScreen {
    private final Screen parent;
    private ServerDropPopup popup;

    ServerDropScreen(Screen parent) {
        super(ServerDropPopup.KEY + "confirm_title");
        this.parent = parent;
    }

    @Override protected ServerDropPopup createView() {
        return popup = new ServerDropPopup(this, font::width,
            link -> ServerAddress.isValidAddress(link.address) && DroppedServer.save(minecraft.gameDirectory,
                new ServerData(link.name, link.address, false).write()),
            () -> minecraft.setScreen(new JoinMultiplayerScreen(parent instanceof TitleScreen ? parent : new TitleScreen())),
            () -> returnTo(parent));
    }

    void confirm(String name, String address) {
        popup.offer(ServerLink.of(name, address));
    }

    private static boolean accepts(Screen screen) {
        return screen instanceof TitleScreen || screen instanceof JoinMultiplayerScreen
            || screen instanceof ServerDropScreen drop && drop.popup.hint();
    }

    private static boolean offer(Screen screen, ServerLink link) {
        if (link == null || Minecraft.getInstance().screen != screen) return false;
        if (screen instanceof ServerDropScreen drop) drop.popup.offer(link);
        else {
            var next = new ServerDropScreen(screen);
            showOver(screen, next);
            if (Minecraft.getInstance().screen == next) next.popup.offer(link);
        }
        return true;
    }

    public static void dropped(Screen screen, List<Path> paths) {
        if (accepts(screen) && paths.size() == 1)
            offer(screen, ServerLink.fromDropPath(paths.get(0).toString()));
    }

    // GLFW exposes completed paths only. On systems without URI drops the WA page
    // can copy the same link, and the hint can be opened explicitly from Add Server.
    public static boolean paste(Screen screen, int key) {
        if (!Screen.isPaste(key) || !accepts(screen) || screen.getFocused() instanceof EditBox) return false;
        return offer(screen, ServerLink.parse(Minecraft.getInstance().keyboardHandler.getClipboard()));
    }

    private static boolean addServer(Button button) {
        return button.getMessage().getContents() instanceof TranslatableContents text && text.getKey().equals("selectServer.add");
    }

    public static void hint(Screen screen) {
        if (!(screen instanceof JoinMultiplayerScreen)) return;
        for (var widget : screen.children()) {
            if (widget instanceof Button button && addServer(button) && button.getTooltip() == null) {
                button.setTooltip(Tooltip.create(Component.translatable(ServerDropPopup.KEY + "shortcut")));
            }
        }
    }

    public static boolean showHint(Screen screen, double x, double y, int buttonId) {
        if (!(screen instanceof JoinMultiplayerScreen) || buttonId != 0 || !Screen.hasShiftDown()) return false;
        var hit = screen.getChildAt(x, y).orElse(null);
        if (hit instanceof Button button && button.active && addServer(button)) {
            showOver(screen, new ServerDropScreen(screen));
            return true;
        }
        return false;
    }
}
