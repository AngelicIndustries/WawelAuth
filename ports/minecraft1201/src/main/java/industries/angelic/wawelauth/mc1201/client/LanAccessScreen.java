package industries.angelic.wawelauth.mc1201.client;

import java.io.File;
import java.util.function.Consumer;

import industries.angelic.wawelauth.client.gui.LanAccessPopup;
import industries.angelic.wawelauth.client.gui.PopupView;
import industries.angelic.wawelauth.mc1201.LoginDirectory;
import industries.angelic.wawelauth.wawelclient.lan.LanProviders;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ShareToLanScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;

public final class LanAccessScreen extends SharedPopupScreen {
    static final String KEY = LanAccessPopup.KEY;
    private final Screen parent;
    private final File world;
    private final LoginDirectory live;

    LanAccessScreen(Screen parent, File world) {
        this(parent, world, null);
    }

    LanAccessScreen(Screen parent, File world, LoginDirectory live) {
        super(KEY + "title");
        this.parent = parent;
        this.world = world;
        this.live = live;
    }

    public static void addButton(Screen parentScreen, Consumer<Button> add) {
        if (!(parentScreen instanceof ShareToLanScreen screen)) return;
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (server == null) return;
        var world = server.getWorldPath(LevelResource.ROOT).toFile();
        var open = Button.builder(Component.translatable(KEY + "button"),
            button -> mc.setScreen(new LanAccessScreen(screen, world)))
            .bounds(screen.width / 2 - 75, 18, 150, 20).build();
        open.active = !ClientAccounts.unavailable();
        open.setTooltip(Tooltip.create(Component.translatable(KEY + "title_tooltip")));
        add.accept(open);
    }

    @Override protected PopupView createView() {
        var registry = ClientAccounts.store().registry;
        return new LanAccessPopup(world, registry, () -> returnTo(parent), live == null ? null : () -> {
            var accepted = LanProviders.accepted(world, registry);
            live.updateLanAccess(LanProviders.toFallbacks(accepted), LanProviders.letsOthersIn(world));
        }, () -> minecraft.setScreen(new AlertScreen(() -> minecraft.setScreen(this),
            title, Component.translatable("wawelauth.gui.lan.invalid"))));
    }
}
