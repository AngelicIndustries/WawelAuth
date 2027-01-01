package industries.angelic.wawelauth.forge1201.client;

import java.io.File;

import industries.angelic.wawelauth.client.gui.LanAccessPopup;
import industries.angelic.wawelauth.client.gui.PopupView;
import industries.angelic.wawelauth.forge1201.LoginDirectory;
import industries.angelic.wawelauth.wawelclient.lan.LanProviders;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ShareToLanScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = "wawelauth", value = Dist.CLIENT)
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

    @SubscribeEvent
    public static void addButton(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof ShareToLanScreen screen)) return;
        var mc = screen.getMinecraft();
        var server = mc.getSingleplayerServer();
        if (server == null) return;
        var world = server.getWorldPath(LevelResource.ROOT).toFile();
        var open = Button.builder(Component.translatable(KEY + "button"),
            button -> mc.setScreen(new LanAccessScreen(screen, world)))
            .bounds(screen.width / 2 - 75, 18, 150, 20).build();
        open.active = !ClientAccounts.unavailable();
        open.setTooltip(Tooltip.create(Component.translatable(KEY + "title_tooltip")));
        event.addListener(open);
    }

    @Override protected PopupView createView() {
        var registry = ClientAccounts.store().registry;
        return new LanAccessPopup(world, registry, () -> minecraft.setScreen(parent), live == null ? null : () -> {
            var accepted = LanProviders.accepted(world, registry);
            live.updateLanAccess(LanProviders.toFallbacks(accepted), LanProviders.letsOthersIn(world));
        }, () -> minecraft.setScreen(new AlertScreen(() -> minecraft.setScreen(this),
            title, Component.translatable("wawelauth.gui.lan.invalid"))));
    }
}
