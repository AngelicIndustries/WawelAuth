package industries.angelic.wawelauth.forge1201.client;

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
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = "wawelauth", value = Dist.CLIENT)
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
    @SubscribeEvent
    public static void paste(ScreenEvent.KeyPressed.Post event) {
        var screen = event.getScreen();
        if (!Screen.isPaste(event.getKeyCode()) || !accepts(screen) || screen.getFocused() instanceof EditBox) return;
        if (offer(screen, ServerLink.parse(Minecraft.getInstance().keyboardHandler.getClipboard()))) event.setCanceled(true);
    }

    private static boolean addServer(Button button) {
        return button.getMessage().getContents() instanceof TranslatableContents text && text.getKey().equals("selectServer.add");
    }

    @SubscribeEvent
    public static void hint(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof JoinMultiplayerScreen)) return;
        for (var widget : event.getListenersList()) {
            if (widget instanceof Button button && addServer(button) && button.getTooltip() == null) {
                button.setTooltip(Tooltip.create(Component.translatable(ServerDropPopup.KEY + "shortcut")));
            }
        }
    }

    @SubscribeEvent
    public static void showHint(ScreenEvent.MouseButtonPressed.Pre event) {
        var screen = event.getScreen();
        if (!(screen instanceof JoinMultiplayerScreen) || event.getButton() != 0 || !Screen.hasShiftDown()) return;
        var hit = screen.getChildAt(event.getMouseX(), event.getMouseY()).orElse(null);
        if (hit instanceof Button button && button.active && addServer(button)) {
            showOver(screen, new ServerDropScreen(screen));
            event.setCanceled(true);
        }
    }
}
