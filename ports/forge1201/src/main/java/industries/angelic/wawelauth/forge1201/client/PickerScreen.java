package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.PopupPalette.*;

import static net.minecraft.client.resources.language.I18n.get;

import java.io.IOException;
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
import industries.angelic.wawelauth.client.gui.PickerPopup;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = "wawelauth", value = Dist.CLIENT)
public final class PickerScreen extends AccountPickerScreen {
    private final ServerData server;
    private final Runnable join;
    private final String originalAddress;
    private final AccountPicker.Target target;
    private ChatPolicy chat = ChatPolicy.UNKNOWN;
    private List<TrustedProvider> providers = List.of();
    private LocalProviderTrust local;
    private String status = "Checking server providers...";
    private boolean started, localShortcut, unadvertised;
    private int queryId;
    private String storageError;
    private AccountPicker picker;

    PickerScreen(Screen parent, ServerData server, Runnable resume) {
        super(parent, Component.translatable("wawelauth.gui.server_picker.join_heading"));
        this.server = server;
        this.originalAddress = server.ip;
        this.join = resume;
        this.target = AccountPicker.Target.JOIN;
    }

    private PickerScreen(JoinMultiplayerScreen parent, ServerSelectionList list, ServerData server) {
        this(parent, list, server, false);
    }

    PickerScreen(JoinMultiplayerScreen parent, ServerSelectionList list, ServerData server, boolean localShortcut) {
        super(parent, Component.translatable("wawelauth.gui.server_picker.heading"));
        this.localShortcut = localShortcut;
        this.originalAddress = server.ip;
        this.target = AccountPicker.Target.SERVER;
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

    private record Result(List<TrustedProvider> providers, String message, ChatPolicy chat, LocalProviderTrust local, boolean unadvertised) {
        Result(String error) {
            this(List.of(), error, ChatPolicy.UNKNOWN, null, false);
        }
    }

    private static Result query(String address, ProviderProxySettings route) {
        try {
            var discovery = Discovery.query(address, route);
            var capabilities = discovery.providers();
            if (!capabilities.isWawelAuthAdvertised()) {
                return new Result(List.of(), "No Wawel Auth announcement", discovery.chat(), null, true);
            }
            var local = LocalProviderTrust.inspect(ClientAccounts.store(), capabilities);
            var accepted = ClientAccounts.providers().stream().filter(p -> {
                if (local != null && local.root.equals(p.apiRoot())) {
                    return local.known != null && local.known.name().equals(p.name());
                }
                return p.acceptedBy(capabilities);
            }).toList();
            return new Result(accepted, accepted.isEmpty() && local == null ? "No matching trusted provider"
                : "Choose an account or sign in.", discovery.chat(), local, false);
        } catch (IOException | RuntimeException e) {
            return new Result("Could not read server providers");
        }
    }

    @Override
    protected PickerPopup createView() {
        if (!started) {
            started = true;
            int request = ++queryId;
            providers = List.of();
            unadvertised = false;
            chat = ChatPolicy.UNKNOWN;
            local = null;
            status = "Checking server providers...";
            String address = server.ip;
            var route = ServerProxy.settings(server);
            CompletableFuture.supplyAsync(() -> query(address, route), Util.ioPool()).thenAcceptAsync(result -> {
                if (request != queryId || minecraft.screen != this || !address.equals(server.ip)) return;
                local = result.local();
                providers = result.providers();
                unadvertised = result.unadvertised();
                status = result.message();
                chat = result.chat();
                rebuildWidgets();
                if (localShortcut) {
                    localShortcut = false;
                    if (local != null) openLocal();
                }
            }, minecraft);
        }
        var selected = ClientAccounts.selected(server);
        long id = ClientAccounts.bindingId(server);
        // A plain server supplies no provider filter. Keep provider sign-in shortcuts announcement-only.
        picker = unadvertised && !ClientAccounts.unavailable()
            ? AccountSelection.allAccounts(ClientAccounts.store().manager, target, id)
            : AccountSelection.picker(ClientAccounts.store(), target, id, providers);
        var popup = new PickerPopup(picker, server.name, this::back,
            ClientAccounts.unavailable() ? null : () -> {
                started = false;
                storageError = null;
                minecraft.setScreen(new ManagerScreen(this, selected));
            }, row -> choose(row, false), this::manage);
        popup.launcher(minecraft.getUser().getName());
        updateFooter(popup, selected != null);
        if (target == AccountPicker.Target.SERVER) popup.join(join, server.isLan());
        if (!server.isLan() && parent instanceof JoinMultiplayerScreen) {
            popup.dialog("wawelauth.gui.server_picker.server_proxy", this::proxy);
            popup.assistance(() -> "wawelauth.gui.server_login." + PluginControls.mode(server).id, this::cyclePlugin);
        }
        String localName = local == null || local.known == null ? null : local.known.name();
        if (local != null) popup.local(localName, true, this::openLocal);
        for (var provider : providers) {
            if (provider.name().equals(localName) || BuiltinProviders.isMojangProvider(provider.name())) continue;
            var oauth = ProviderOAuthClients.resolve(provider.name());
            if (oauth != null && !oauth.matchesRoot(provider.apiRoot())) continue;
            popup.signIn("Sign in to " + provider.name() + "...",
                () -> ClientAccounts.openLogin(this, provider, "", this::loginFinished));
        }
        return popup;
    }

    @Override protected void manage(AccountPicker.Row row) {
        started = false;
        storageError = null;
        super.manage(row);
    }

    private void openLocal() {
        started = false;
        minecraft.setScreen(new LocalAuthScreen(this, server, local));
    }

    private void cyclePlugin() {
        var mode = PluginControls.mode(server);
        ((PluginControls.Entry) server).wawelauth$forms(mode.next().bind(server.ip));
        ((JoinMultiplayerScreen) parent).getServers().save();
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

    private void updateFooter(PickerPopup popup, boolean lacksChatKey) {
        if (storageError != null || ClientAccounts.unavailable()) {
            popup.status(storageError != null ? storageError : "Cannot open WA account store.", DANGER, null);
            return;
        }
        if (ClientAccounts.missing(server)) {
            popup.status("Saved account unavailable. Choose again.", WARNING, null);
            return;
        }
        var notice = providers.isEmpty() && !lacksChatKey ? ChatPolicy.Notice.NONE : chat.notice(lacksChatKey);
        if (notice == ChatPolicy.Notice.NONE) {
            popup.status(status, TEXT_SECONDARY, null);
            return;
        }
        boolean missing = notice == ChatPolicy.Notice.MISSING_KEY;
        String key = "wawelauth.gui.chat." + (missing ? "missing_key" : "reports_off");
        popup.status(get(key), missing ? WARNING : THEME_LIGHTER,
            get(notice == ChatPolicy.Notice.BOTH ? "wawelauth.gui.chat.both.detail" : key + ".detail"));
    }

    void loginFinished(long id) {
        choose(AccountSelection.row(ClientAccounts.store().manager.getAccount(id), null), true);
    }

    private void choose(AccountPicker.Row row, boolean login) {
        if (!picker.isOpen()) return;
        if (!originalAddress.equals(server.ip)) {
            back();
            return;
        }
        long current = ClientAccounts.bindingId(server);
        var store = ClientAccounts.store();
        var account = row == null ? null : AccountSelection.choose(store, picker, row, current, login);
        boolean launcher = row == null && !login && picker.select(null, null, current, false).saves();
        if (account == null && !launcher) {
            reloadChanged();
            return;
        }
        ((ServerBinding.Entry) server).wawelauth$setBinding(ServerBinding.of(server, account));
        if (!server.isLan() && parent instanceof JoinMultiplayerScreen screen) screen.getServers().save();
        storageError = null;
        if (target == AccountPicker.Target.JOIN) {
            var live = row == null ? null : AccountSelection.row(store.manager.getAccount(row.id), null);
            picker.resumeJoin(live, ClientAccounts.bindingId(server), this::reloadChanged, join);
            return;
        }
        refreshPicker();
    }

    private void reloadChanged() {
        storageError = "Account changed. Select it again.";
        refreshPicker();
    }

    private void refreshPicker() {
        if (minecraft.screen == this) rebuildWidgets();
        else minecraft.setScreen(this);
    }
}
