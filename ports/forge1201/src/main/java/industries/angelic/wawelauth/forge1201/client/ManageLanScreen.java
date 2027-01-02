package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.ManageLanPopup.KEY;
import static net.minecraft.client.resources.language.I18n.get;

import java.util.List;

import industries.angelic.wawelauth.client.gui.ManageLanPopup;
import industries.angelic.wawelauth.client.gui.PopupView;
import industries.angelic.wawelauth.mc1201.LoginDirectory;
import industries.angelic.wawelauth.mc1201.ServerRuntime;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = "wawelauth", value = Dist.CLIENT)
public final class ManageLanScreen extends SharedPopupScreen implements ManageLanPopup.Host<GameType, E4mcRelay.Address> {
    private final PauseScreen parent;
    private final IntegratedServer server;
    private final LoginDirectory directory;

    private ManageLanScreen(PauseScreen parent, IntegratedServer server) {
        super(KEY + "manage_title");
        this.parent = parent;
        this.server = server;
        directory = ServerRuntime.directory();
    }

    @SubscribeEvent
    public static void pause(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof PauseScreen screen) || screen.children().isEmpty()) return;
        var mc = screen.getMinecraft();
        var server = mc.getSingleplayerServer();
        if (server == null || !server.isPublished() || ServerRuntime.directory() == null) return;
        // Forge uses Open to LAN's old slot for Player Reporting once the world is public.
        event.addListener(Button.builder(Component.translatable(KEY + "manage"),
            b -> mc.setScreen(new ManageLanScreen(screen, server)))
            .bounds(screen.width - 110, 6, 104, 20).build());
    }

    @Override protected PopupView createView() {
        var modes = List.of(GameType.SURVIVAL, GameType.SPECTATOR, GameType.CREATIVE, GameType.ADVENTURE);
        return new ManageLanPopup<>(this, modes, server.getForcedGameType(),
            server.getPlayerList().isAllowCheatsForAllPlayers(), true);
    }

    @Override public boolean current() {
        return ServerRuntime.directory() == directory && server.isPublished();
    }

    @Override public String port() { return Integer.toString(server.getPort()); }
    @Override public E4mcRelay.Address relay() { return E4mcRelay.address(); }

    @Override public String display(E4mcRelay.Address address) {
        return address.hidden() ? get(KEY + "hidden") : address.domain();
    }

    @Override public void copy(E4mcRelay.Address address) {
        minecraft.keyboardHandler.setClipboard(address.domain());
    }

    @Override public String modeLabel(GameType mode) { return mode.getShortDisplayName().getString(); }

    @Override public void setMode(GameType mode) {
        server.execute(() -> {
            if (current()) ((LanControl.Publication) server).wawelauth$gameMode(mode);
        });
    }

    @Override public void setCheats(boolean enabled) {
        server.execute(() -> {
            if (current()) LanControl.setCheats(server, enabled);
        });
    }

    @Override public void access() {
        minecraft.setScreen(new LanAccessScreen(this, server.getWorldPath(LevelResource.ROOT).toFile(), directory));
    }

    @Override public void stop() {
        server.execute(() -> {
            boolean closed = current() && ((LanControl.Publication) server).wawelauth$stop();
            minecraft.execute(() -> {
                if (minecraft.getSingleplayerServer() != server) return;
                minecraft.gui.getChat().addMessage(Component.translatable(KEY + (closed ? "stopped" : "stop_failed")));
                if (minecraft.screen == this) minecraft.setScreen(null);
            });
        });
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void done() { minecraft.setScreen(parent); }
}
