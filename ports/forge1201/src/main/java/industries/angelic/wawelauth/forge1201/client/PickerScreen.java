package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.PopupPalette.*;

import static net.minecraft.client.resources.language.I18n.get;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import industries.angelic.wawelauth.client.picker.AccountPicker;
import industries.angelic.wawelauth.client.gui.ProxyEditorTarget;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxySettings;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.multiplayer.resolver.ServerNameResolver;
import industries.angelic.wawelauth.wawelclient.AccountSelection;
import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.LocalProviderTrust;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import industries.angelic.wawelauth.wawelclient.oauth.ProviderOAuthClients;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = "wawelauth", value = Dist.CLIENT)
public final class PickerScreen extends AccountPopup {
    private final ServerData server;
    private final Runnable join;
    private ChatPolicy chat = ChatPolicy.UNKNOWN;
    private List<TrustedProvider> providers = List.of();
    private LocalProviderTrust local;
    private String status = "Checking server providers...";
    private Component detail;
    private String footer;
    private int footerColor;
    private boolean started;
    private int queryId;
    private int page;
    private String storageError;
    private AccountPicker picker;

    private PickerScreen(JoinMultiplayerScreen parent, ServerSelectionList list, ServerData server) {
        super(parent, "Select account");
        this.server = server;
        this.join = () -> {
            // Keep the multiplayer screen's normal join path, including other mods' prompts.
            if (server.isLan()) {
                // Vanilla creates a fresh ServerData for a discovered world. Keep this choice for this join only.
                ConnectScreen.startConnecting(parent, parent.getMinecraft(), ServerAddress.parseString(server.ip), server, false);
            } else if (list.getSelected() instanceof ServerSelectionList.OnlineServerEntry entry
                && entry.getServerData() == server) parent.joinSelectedServer();
            else onClose();
        };
    }

    @SubscribeEvent
    public static void multiplayer(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof JoinMultiplayerScreen screen)) return;
        for (var child : screen.children()) {
            if (!(child instanceof ServerSelectionList list)) continue;
            event.addListener(ManagerScreen.logo(screen));
            event.addListener(Button.builder(Component.literal("Wawel Auth"), b -> {
                if (list.getSelected() instanceof ServerSelectionList.OnlineServerEntry row) {
                    screen.getMinecraft().setScreen(new PickerScreen(screen, list, row.getServerData()));
                } else if (list.getSelected() instanceof ServerSelectionList.NetworkServerEntry row) {
                    var lan = row.getServerData();
                    var data = new ServerData(lan.getMotd(), lan.getAddress(), true);
                    screen.getMinecraft().setScreen(new PickerScreen(screen, list, data));
                }
            }).bounds(screen.width - 110, 6, 80, 20).build(builder -> new Button(builder) {
                @Override
                public void renderWidget(GuiGraphics g, int x, int y, float tick) {
                    active = list.getSelected() instanceof ServerSelectionList.OnlineServerEntry
                        || list.getSelected() instanceof ServerSelectionList.NetworkServerEntry;
                    super.renderWidget(g, x, y, tick);
                }
            }));
            break;
        }
    }

    private record Result(List<TrustedProvider> providers, String message, ChatPolicy chat, LocalProviderTrust local) {
        Result(String error) {
            this(List.of(), error, ChatPolicy.UNKNOWN, null);
        }
    }

    private static Result query(String address, ProviderProxySettings route) {
        try {
            var discovery = Discovery.query(address, route);
            var capabilities = discovery.providers();
            if (!capabilities.isWawelAuthAdvertised()) {
                return new Result(List.of(), "No Wawel Auth announcement", discovery.chat(), null);
            }
            var local = LocalProviderTrust.inspect(ClientAccounts.store(), capabilities);
            var accepted = ClientAccounts.providers().stream().filter(p -> {
                if (local != null && local.root.equals(p.apiRoot())) {
                    return local.known != null && local.known.name().equals(p.name());
                }
                return p.acceptedBy(capabilities);
            }).toList();
            return new Result(accepted, accepted.isEmpty() && local == null ? "No matching trusted provider"
                : "Choose an account or sign in.", discovery.chat(), local);
        } catch (IOException | RuntimeException e) {
            return new Result("Could not read server providers");
        }
    }

    @Override
    protected void init() {
        if (!started) {
            started = true;
            int request = ++queryId;
            providers = List.of();
            chat = ChatPolicy.UNKNOWN;
            local = null;
            status = "Checking server providers...";
            String address = server.ip;
            var route = ServerProxy.settings(server);
            CompletableFuture.supplyAsync(() -> query(address, route), Util.ioPool()).thenAcceptAsync(result -> {
                if (request != queryId || minecraft.screen != this || !address.equals(server.ip)) return;
                local = result.local();
                providers = result.providers();
                status = result.message();
                chat = result.chat();
                rebuildWidgets();
            }, minecraft);
        }
        var selected = ClientAccounts.selected(server);
        updateFooter(selected != null);
        var rows = new ArrayList<Row>();
        picker = ClientAccounts.picker(selected == null ? -1 : selected.id, providers);
        rows.add(new Row(minecraft.getUser().getName() + "   (Launcher)", () -> choose(null, false), selected == null && !ClientAccounts.missing(server)));
        String localName = local == null || local.known == null ? null : local.known.name();
        for (var account : picker.rows) {
            String label = account.isLocalTo(localName) ? "§d§o" + get("wawelauth.gui.server_tooltip.local") + "§r"
                : account.providerLabel;
            rows.add(new Row(account.name + "   (" + label + ")", () -> choose(account, false),
                account.id == picker.selectedId));
        }
        if (local != null) {
            rows.add(new Row("§d" + get("wawelauth.gui.server_picker.manage_local_auth"), () -> {
                started = false;
                minecraft.setScreen(new LocalAuthScreen(this, server, local));
            }, false));
        }
        for (var provider : providers) {
            if (provider.name().equals(localName) || BuiltinProviders.isMojangProvider(provider.name())) continue;
            var oauth = ProviderOAuthClients.resolve(provider.name());
            if (oauth != null && !oauth.matchesRoot(provider.apiRoot())) continue;
            rows.add(new Row("Sign in to " + provider.name() + "...",
                () -> ClientAccounts.openLogin(this, provider, "", this::loginFinished), false));
        }
        int step = CONTROL_HEIGHT + FORM_GAP;
        int perPage = Math.max(1, (height - 120) / step);
        page = Math.min(page, (rows.size() - 1) / perPage);
        int start = page * perPage, end = Math.min(rows.size(), start + perPage);
        boolean pages = rows.size() > perPage;
        int controls = server.isLan() ? 34 : 56;
        frame(36 + controls + (end - start) * step);
        if (!server.isLan()) button(left, top + 10, inner - 110, Component.translatable("wawelauth.gui.server_picker.server_proxy").getString(),
            false, this::proxy);
        if (!ClientAccounts.unavailable()) {
            button(server.isLan() ? left : left + inner - 104, top + 10, server.isLan() ? inner : 104, Component.translatable("wawelauth.gui.common.manage_accounts").getString(),
                false, () -> {
                    started = false;
                    storageError = null;
                    minecraft.setScreen(new ManagerScreen(this, selected));
                });
        }
        if (!server.isLan()) addPluginControls();
        int y = top + controls;
        for (var row : rows.subList(start, end)) {
            button(left, y, inner, (row.active ? "> " : "") + row.label, row.active, row.action);
            y += step;
        }
        if (pages) {
            button(left + inner - 42, top - 3, 18, "<", false, () -> { page--; rebuildWidgets(); }).active = page > 0;
            button(left + inner - 18, top - 3, 18, ">", false, () -> { page++; rebuildWidgets(); }).active = end < rows.size();
        }
        int half = (inner - FORM_GAP) / 2;
        button(left, bottom - CONTROL_HEIGHT, half, get(server.isLan() ? "gui.cancel" : "gui.done"), false, this::onClose);
        button(left + half + FORM_GAP, bottom - CONTROL_HEIGHT, half, "Join Server", true, join);
    }

    private void addPluginControls() {
        var mode = PluginControls.mode(server);
        var forms = button(left, top + 32, inner, get("wawelauth.gui.server_login." + mode.id), false, () -> {
            ((PluginControls.Entry) server).wawelauth$forms(mode.next().bind(server.ip));
            ((JoinMultiplayerScreen) parent).getServers().save();
            rebuildWidgets();
        });
        forms.setTooltip(Tooltip.create(Component.translatable("wawelauth.gui.server_login.tooltip")));
    }

    private void proxy() {
        String original = server.ip;
        var address = ServerAddress.parseString(original);
        var target = ProxyEditorTarget.server(server.name, address.getHost(), address.getPort(), ServerProxy.settings(server),
            () -> ServerNameResolver.DEFAULT.resolveAddress(address).orElseThrow(() -> new IllegalArgumentException("Unknown server")).asInetSocketAddress(),
            settings -> {
                if (!server.ip.equals(original)) throw new IllegalStateException("Server address changed");
                ((ServerProxy.Entry) server).wawelauth$route(new ServerProxy(original, settings));
                ((JoinMultiplayerScreen) parent).getServers().save();
            });
        started = false;
        queryId++;
        minecraft.setScreen(new ProxyScreen(this, target));
    }

    @Override protected String heading() {
        return getTitle().getString() + " - " + server.ip;
    }

    private void updateFooter(boolean lacksChatKey) {
        footer = status;
        footerColor = TEXT_SECONDARY;
        detail = null;
        if (storageError != null || ClientAccounts.unavailable()) {
            footer = storageError != null ? storageError : "Cannot open WA account store.";
            footerColor = DANGER;
            return;
        }
        if (ClientAccounts.missing(server)) {
            footer = "Saved account unavailable. Choose again.";
            footerColor = WARNING;
            return;
        }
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

    private record Row(String label, Runnable action, boolean active) {}

    void loginFinished(long id) {
        signedIn(AccountSelection.row(ClientAccounts.store().manager.getAccount(id), null));
    }

    void signedIn(AccountPicker.Row row) {
        choose(row, true);
    }

    private void choose(AccountPicker.Row row, boolean login) {
        var current = ClientAccounts.selected(server);
        var account = row == null ? null : ClientAccounts.choose(picker, row, current == null ? -1 : current.id, login);
        if (account == null && (login || row != null)) {
            storageError = "Account changed. Select it again.";
        } else {
            ClientAccounts.select(server, account);
            if (!server.isLan()) ((JoinMultiplayerScreen) parent).getServers().save();
            storageError = null;
        }
        page = 0;
        if (minecraft.screen == this) rebuildWidgets();
        else minecraft.setScreen(this);
    }

    @Override
    protected void content(GuiGraphics g) {
        g.drawString(font, font.plainSubstrByWidth(footer, inner), left, bottom - 33, footerColor);
    }
}
