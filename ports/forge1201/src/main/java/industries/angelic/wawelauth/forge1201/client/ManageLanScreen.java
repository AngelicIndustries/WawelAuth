package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.PopupPalette.*;
import static net.minecraft.client.resources.language.I18n.get;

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
        frame(152);
        int half = (inner - FORM_GAP) / 2;
        button(left, top + 46, inner, get("selectWorld.gameMode") + " " + mode.getShortDisplayName().getString(),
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
        button(left, top + 70, inner, get(LanAccessScreen.KEY + "button"), false, () ->
            minecraft.setScreen(new LanAccessScreen(this, server.getWorldPath(LevelResource.ROOT).toFile(), directory)));
        button(left, top + 108, inner, get("selectWorld.allowCommands") + " " + get(cheats ? "options.on" : "options.off"),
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
        g.drawString(font, get(KEY + "new_players"), left, top + 33, TEXT_SECONDARY);
        g.drawString(font, get(KEY + "everyone"), left, top + 96, TEXT_SECONDARY);
    }
}
