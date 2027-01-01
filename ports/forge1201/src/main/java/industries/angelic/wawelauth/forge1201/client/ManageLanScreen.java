package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.PopupPalette.*;
import static net.minecraft.client.resources.language.I18n.get;

import java.util.Objects;

import industries.angelic.wawelauth.forge1201.LoginDirectory;
import industries.angelic.wawelauth.forge1201.WawelForge;
import net.minecraft.client.gui.GuiGraphics;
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
public final class ManageLanScreen extends AccountPopup {
    private static final String KEY = "wawelauth.gui.lan.";
    private final IntegratedServer server;
    private final LoginDirectory directory;
    private GameType mode;
    private boolean cheats;
    private boolean stopping;
    private E4mcRelay.Address relay;
    private Button copy;
    private int copiedTicks;

    private ManageLanScreen(PauseScreen parent, IntegratedServer server) {
        super(parent, get(KEY + "manage_title"));
        this.server = server;
        directory = WawelForge.directory();
        mode = server.getForcedGameType();
        cheats = server.getPlayerList().isAllowCheatsForAllPlayers();
    }

    @SubscribeEvent
    public static void pause(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof PauseScreen screen) || screen.children().isEmpty()) return;
        var mc = screen.getMinecraft();
        var server = mc.getSingleplayerServer();
        if (server == null || !server.isPublished() || WawelForge.directory() == null) return;
        // Forge uses Open to LAN's old slot for Player Reporting once the world is public.
        event.addListener(Button.builder(Component.translatable(KEY + "manage"),
            b -> mc.setScreen(new ManageLanScreen(screen, server)))
            .bounds(screen.width - 110, 6, 104, 20).build());
    }

    private boolean current() {
        return WawelForge.directory() == directory && server.isPublished();
    }

    @Override protected void init() {
        copiedTicks = 0;
        relay = E4mcRelay.address();
        frame(relay == null ? 152 : 176);
        if (relay != null) {
            int width = Math.min(inner - 80, font.width(get(KEY + "copy_e4mc")) + 14);
            copy = button(left + inner - width, top + 27, width, get(KEY + "copy_e4mc"), false, () -> {
                if (!current() || !relay.equals(E4mcRelay.address())) return;
                minecraft.keyboardHandler.setClipboard(relay.domain());
                copy.setMessage(Component.translatable(KEY + "copied"));
                copiedTicks = 30;
            });
        }
        int half = (inner - FORM_GAP) / 2;
        button(left, bottom - 106, inner, get("selectWorld.gameMode") + " " + mode.getShortDisplayName().getString(),
            false, () -> {
                var next = switch (mode) {
                    case SURVIVAL -> GameType.SPECTATOR;
                    case SPECTATOR -> GameType.CREATIVE;
                    case CREATIVE -> GameType.ADVENTURE;
                    case ADVENTURE -> GameType.SURVIVAL;
                };
                mode = next;
                server.execute(() -> {
                    if (current()) ((LanControl.Publication) server).wawelauth$gameMode(next);
                });
                rebuildWidgets();
            });
        button(left, bottom - 82, inner, get(LanAccessScreen.KEY + "button"), false, () ->
            minecraft.setScreen(new LanAccessScreen(this, server.getWorldPath(LevelResource.ROOT).toFile(), directory)));
        button(left, bottom - 44, inner, get("selectWorld.allowCommands") + " " + get(cheats ? "options.on" : "options.off"),
            cheats, () -> {
                boolean next = !cheats;
                cheats = next;
                server.execute(() -> {
                    if (current()) LanControl.setCheats(server, next);
                });
                rebuildWidgets();
            });
        button(left, bottom - CONTROL_HEIGHT, half, "§c" + get(KEY + "stop"), false, this::stop);
        button(left + half + FORM_GAP, bottom - CONTROL_HEIGHT, half, get("gui.done"), true, this::onClose);
    }

    @Override public void tick() {
        if (stopping) return;
        if (!Objects.equals(relay, E4mcRelay.address())) rebuildWidgets();
        if (copiedTicks > 0 && --copiedTicks == 0) copy.setMessage(Component.translatable(KEY + "copy_e4mc"));
    }

    private void stop() {
        if (stopping) return;
        stopping = true;
        clearWidgets();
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
    @Override public boolean shouldCloseOnEsc() { return !stopping; }

    @Override protected void content(GuiGraphics g) {
        g.drawString(font, get(KEY + "port", server.getPort()), left, top + 14, TEXT_SECONDARY);
        if (relay != null) {
            String label = relay.hidden() ? get("text.e4mc_minecraft.hiddenDomain") : relay.domain();
            small(g, get(KEY + "e4mc", label), left, top + 33, copy.getX() - left - FORM_GAP, TEXT_SECONDARY);
        }
        g.drawString(font, get(KEY + "new_players"), left, bottom - 119, TEXT_SECONDARY);
        g.drawString(font, get(KEY + "everyone"), left, bottom - 56, TEXT_SECONDARY);
    }
}
