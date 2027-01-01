package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.PopupPalette.*;
import static net.minecraft.client.resources.language.I18n.get;

import java.io.File;
import java.io.IOException;

import industries.angelic.wawelauth.client.gui.ProviderDisplayName;
import industries.angelic.wawelauth.forge1201.LoginDirectory;
import industries.angelic.wawelauth.wawelclient.WorldAuthSettings;
import industries.angelic.wawelauth.wawelclient.lan.LanProviders;
import net.minecraft.client.gui.GuiGraphics;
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
public final class LanAccessScreen extends AccountPopup {
    static final String KEY = "wawelauth.gui.lan_providers.";
    private final File world;
    private final LoginDirectory live;
    private int page;

    LanAccessScreen(Screen parent, File world) {
        this(parent, world, null);
    }

    LanAccessScreen(Screen parent, File world, LoginDirectory live) {
        super(parent, get(KEY + "title"));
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

    @Override protected void init() {
        var rows = LanProviders.rows(world, ClientAccounts.store().registry);
        int step = CONTROL_HEIGHT + FORM_GAP;
        int count = Math.max(1, (height - 112) / step);
        page = Math.min(page, Math.max(0, rows.size() - 1) / count);
        int start = page * count, end = Math.min(start + count, rows.size());
        boolean pages = rows.size() > count;
        frame(18 + step * (end - start + (pages ? 2 : 1)) + CONTROL_HEIGHT);
        int y = top + 18;
        for (var row : rows.subList(start, end)) {
            toggle(y, ProviderDisplayName.displayName(row.provider.getName()), row.accepted,
                () -> LanProviders.setAccepted(world, row.provider, !row.accepted));
            y += step;
        }
        if (pages) {
            button(left, y, 18, "<", false, () -> { page--; rebuildWidgets(); }).active = page > 0;
            button(left + inner - 18, y, 18, ">", false, () -> { page++; rebuildWidgets(); }).active = end < rows.size();
            y += step;
        }
        boolean offline = LanProviders.letsOthersIn(world);
        toggle(y, get(KEY + "offline_players"), offline, () -> LanProviders.setLetsOthersIn(world, !offline))
            .setTooltip(Tooltip.create(Component.translatable(KEY + "offline_players_tooltip")));
        button(left, bottom - CONTROL_HEIGHT, inner, get("gui.done"), true, this::onClose);
    }

    private Button toggle(int y, String name, boolean enabled, Runnable change) {
        return button(left, y, inner, (enabled ? "[x] " : "[ ] ") + name, enabled, () -> {
            var previous = WorldAuthSettings.load(world);
            try {
                change.run();
                if (live != null) {
                    var accepted = LanProviders.accepted(world, ClientAccounts.store().registry);
                    live.updateLanAccess(LanProviders.toFallbacks(accepted), LanProviders.letsOthersIn(world));
                }
            } catch (IOException | IllegalArgumentException failed) {
                WorldAuthSettings.save(world, previous);
                minecraft.setScreen(new AlertScreen(() -> minecraft.setScreen(this),
                    title, Component.translatable("wawelauth.gui.lan.invalid")));
                return;
            }
            rebuildWidgets();
        });
    }

    @Override protected void content(GuiGraphics graphics) {}
}
