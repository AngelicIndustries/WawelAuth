package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.PopupPalette.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;

@Mod.EventBusSubscriber(modid = "wawelauth", value = Dist.CLIENT)
public final class PickerScreen extends AccountPopup {
    private final ServerData server;
    private final Runnable join;
    private ChatPolicy chat = ChatPolicy.UNKNOWN;
    private List<TrustedProvider> providers = List.of();
    private String status = "Checking server providers...";
    private Component detail;
    private String footer;
    private int footerColor;
    private boolean started;
    private int page;

    private PickerScreen(JoinMultiplayerScreen parent, ServerSelectionList list, ServerData server) {
        super(parent, "Select account");
        this.server = server;
        this.join = () -> {
            // Keep the multiplayer screen's normal join path, including other mods' prompts.
            if (list.getSelected() instanceof ServerSelectionList.OnlineServerEntry entry
                && entry.getServerData() == server) parent.joinSelectedServer();
            else onClose();
        };
    }

    @SubscribeEvent
    public static void multiplayer(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof JoinMultiplayerScreen screen)) return;
        for (var child : screen.children()) {
            if (!(child instanceof ServerSelectionList list)) continue;
            event.addListener(Button.builder(Component.literal("Wawel Auth"), b -> {
                if (list.getSelected() instanceof ServerSelectionList.OnlineServerEntry row) {
                    screen.getMinecraft().setScreen(new PickerScreen(screen, list, row.getServerData()));
                }
            }).bounds(screen.width - 86, 6, 80, 20).build(builder -> new Button(builder) {
                @Override
                public void renderWidget(GuiGraphics g, int x, int y, float tick) {
                    active = list.getSelected() instanceof ServerSelectionList.OnlineServerEntry;
                    super.renderWidget(g, x, y, tick);
                }
            }));
            break;
        }
    }

    private record Result(List<TrustedProvider> providers, String message, ChatPolicy chat) {
        Result(String error) {
            this(List.of(), error, ChatPolicy.UNKNOWN);
        }
    }

    private static Result query(String address) {
        List<TrustedProvider> trusted;
        try {
            trusted = TrustedProvider.load(FMLPaths.CONFIGDIR.get().resolve("wawelauth/client-providers.json"));
        } catch (IOException | RuntimeException e) {
            return new Result("Check client-providers.json");
        }
        try {
            var discovery = Discovery.query(address);
            var capabilities = discovery.providers();
            if (!capabilities.isWawelAuthAdvertised()) {
                return new Result(List.of(), "No Wawel Auth announcement", discovery.chat());
            }
            var accepted = trusted.stream().filter(p -> p.acceptedBy(capabilities)).toList();
            return new Result(accepted, accepted.isEmpty() ? "No matching trusted provider"
                : "Accounts stay signed in until you quit.", discovery.chat());
        } catch (IOException | RuntimeException e) {
            return new Result("Could not read server providers");
        }
    }

    @Override
    protected void init() {
        if (!started) {
            started = true;
            String address = server.ip;
            CompletableFuture.supplyAsync(() -> query(address), Util.ioPool()).thenAcceptAsync(result -> {
                providers = result.providers();
                status = result.message();
                chat = result.chat();
                if (minecraft.screen == this) rebuildWidgets();
            }, minecraft);
        }
        var selected = ClientAccounts.selected(server);
        updateFooter(selected != null);
        var rows = new ArrayList<Row>();
        rows.add(new Row(minecraft.getUser().getName() + "   (Launcher)", null, () -> choose(null), selected == null));
        for (var account : ClientAccounts.accounts()) {
            if (account == selected || providers.contains(account.provider)) {
                rows.add(new Row(account.identity().getName() + "   (" + account.provider.name() + ")",
                    account, () -> choose(account), account == selected));
            }
        }
        for (var provider : providers) {
            rows.add(new Row("Sign in to " + provider.name() + "...", null,
                () -> minecraft.setScreen(new SignInScreen(this, provider)), false));
        }
        int step = CONTROL_HEIGHT + FORM_GAP;
        int perPage = Math.max(1, (height - 96) / step);
        page = Math.min(page, (rows.size() - 1) / perPage);
        int start = page * perPage, end = Math.min(rows.size(), start + perPage);
        boolean pages = rows.size() > perPage;
        frame(68 + (end - start) * step);
        int y = top + 32;
        for (var row : rows.subList(start, end)) {
            int w = row.account == null ? inner : inner - step;
            button(left, y, w, (row.active ? "> " : "") + row.label, row.active, row.action);
            if (row.account != null) {
                button(left + inner - CONTROL_HEIGHT, y, CONTROL_HEIGHT, "x", false, () -> {
                    ClientAccounts.forget(row.account);
                    rebuildWidgets();
                }).setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Forget on all servers")));
            }
            y += step;
        }
        if (pages) {
            button(left + inner - 42, top - 3, 18, "<", false, () -> { page--; rebuildWidgets(); }).active = page > 0;
            button(left + inner - 18, top - 3, 18, ">", false, () -> { page++; rebuildWidgets(); }).active = end < rows.size();
        }
        int half = (inner - FORM_GAP) / 2;
        button(left, bottom - CONTROL_HEIGHT, half, "Done", false, this::onClose);
        button(left + half + FORM_GAP, bottom - CONTROL_HEIGHT, half, "Join Server", true, join);
    }

    private void updateFooter(boolean lacksChatKey) {
        footer = status;
        footerColor = TEXT_SECONDARY;
        detail = null;
        if (providers.isEmpty() && !lacksChatKey) return;
        var notice = chat.notice(lacksChatKey);
        if (notice == ChatPolicy.Notice.NONE) return;
        boolean missing = notice == ChatPolicy.Notice.MISSING_KEY;
        String key = "wawelauth.gui.chat." + (missing ? "missing_key" : "reports_off");
        footer = Component.translatable(key).getString();
        footerColor = missing ? WARNING : THEME_LIGHTER;
        detail = Component.translatable(notice == ChatPolicy.Notice.BOTH
            ? "wawelauth.gui.chat.both.detail" : key + ".detail");
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        if (detail != null && mouseX >= left && mouseX < left + inner
            && mouseY >= bottom - 35 && mouseY < bottom - 22) setTooltipForNextRenderPass(detail);
    }

    private record Row(String label, ClientAccount account, Runnable action, boolean active) {}

    void choose(ClientAccount account) {
        ClientAccounts.select(server, account);
        page = 0;
        if (minecraft.screen == this) rebuildWidgets();
        else minecraft.setScreen(this);
    }

    @Override
    protected void content(GuiGraphics g) {
        g.drawString(font, font.plainSubstrByWidth(server.ip, inner), left, top + 16, TEXT_SECONDARY);
        g.drawString(font, font.plainSubstrByWidth(footer, inner), left, bottom - 33, footerColor);
    }
}
