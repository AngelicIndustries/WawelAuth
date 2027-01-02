package industries.angelic.wawelauth.mc1201.client;

import static industries.angelic.wawelauth.client.gui.PopupPalette.*;

import static net.minecraft.client.resources.language.I18n.get;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;

import industries.angelic.wawelauth.client.picker.AccountPicker;
import industries.angelic.wawelauth.client.gui.LocalAuthPopup;
import industries.angelic.wawelauth.client.gui.ProxyEditorTarget;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxySettings;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.multiplayer.resolver.ServerNameResolver;
import industries.angelic.wawelauth.wawelclient.AccountSelection;
import industries.angelic.wawelauth.wawelclient.AccountActionPolicy;
import industries.angelic.wawelauth.wawelclient.ServerCapabilities;
import industries.angelic.wawelauth.wawelclient.LocalProviderTrust;
import net.minecraft.Util;
import industries.angelic.wawelauth.client.gui.PickerPopup;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;

public final class PickerScreen extends AccountPickerScreen {
    private final ServerData server;
    private final Runnable join;
    private final String originalAddress;
    private final AccountPicker.Target target;
    private ChatPolicy chat = ChatPolicy.UNKNOWN;
    private LocalProviderTrust local;
    private ServerCapabilities capabilities;
    private String bound;
    private boolean started, localShortcut;
    private int queryId;
    private String storageError;
    private String inactiveProfile;
    private AccountPicker picker;

    PickerScreen(Screen parent, ServerData server, Runnable resume) {
        super(parent, Component.translatable("wawelauth.gui.server_picker.join_heading"));
        this.server = server;
        this.originalAddress = server.ip;
        this.join = resume;
        this.target = AccountPicker.Target.JOIN;
    }

    PickerScreen(JoinMultiplayerScreen parent, ServerData server, boolean localShortcut) {
        super(parent, Component.translatable("wawelauth.gui.server_picker.heading"));
        this.localShortcut = localShortcut;
        this.originalAddress = server.ip;
        this.target = AccountPicker.Target.SERVER;
        this.server = server;
        this.join = null;
    }

    private record Result(ServerCapabilities capabilities, ChatPolicy chat, LocalProviderTrust local) {}

    private static Result query(String address, ProviderProxySettings route) {
        try {
            var discovery = Discovery.query(address, route);
            return new Result(discovery.providers(), discovery.chat(),
                LocalProviderTrust.inspect(ClientAccounts.store(), discovery.providers()));
        } catch (IOException | RuntimeException e) {
            return new Result(null, ChatPolicy.UNKNOWN, null);
        }
    }

    @Override
    protected PickerPopup createView() {
        if (!started) {
            started = true;
            int request = ++queryId;
            capabilities = null;
            chat = ChatPolicy.UNKNOWN;
            local = null;
            String address = server.ip;
            var route = ServerProxy.settings(server);
            CompletableFuture.supplyAsync(() -> query(address, route), Util.ioPool()).thenAcceptAsync(result -> {
                if (request != queryId || minecraft.screen != this || !address.equals(server.ip)) return;
                local = result.local();
                capabilities = result.capabilities();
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
        var store = ClientAccounts.store();
        picker = AccountSelection.allAccounts(store == null ? null : store.manager, target, id);
        var popup = new PickerPopup(picker, server.name, this::back,
            ClientAccounts.unavailable() ? null : () -> {
                leavingPicker();
                minecraft.setScreen(new ManagerScreen(this, selected));
            }, row -> choose(row, false), this::manage);
        updateFooter(popup, selected != null && !ChatPolicy.nativeProfile(selected, minecraft.getUser()));
        if (!server.isLan() && parent instanceof JoinMultiplayerScreen) {
            popup.dialog("wawelauth.gui.server_picker.server_proxy", this::proxy);
            popup.assistance(() -> "wawelauth.gui.server_login." + PluginControls.mode(server).id, this::cyclePlugin);
        }
        if (local != null) {
            String name = local.known == null ? null : local.known.name();
            var actions = AccountActionPolicy.forServer(capabilities, name == null ? null : store.registry.getProvider(name));
            popup.local(name, true, this::openLocal);
            if (!local.conflict) popup.credentials(() -> openLocal(LocalAuthPopup.Action.LOGIN),
                actions.canRegister() ? () -> openLocal(LocalAuthPopup.Action.REGISTER) : null);
        }
        return popup;
    }

    private void leavingPicker() {
        started = false;
        queryId++;
        storageError = null;
        inactiveProfile = null;
        bound = null;
    }

    @Override protected void manage(AccountPicker.Row row) {
        leavingPicker();
        super.manage(row);
    }

    private void openLocal() {
        if (local.known == null) {
            openLocal(LocalAuthPopup.Action.REVIEW);
            return;
        }
        var store = ClientAccounts.store();
        if (!originalAddress.equals(server.ip)) {
            back();
            return;
        }
        if (store == null || !local.current(store, local.known)) {
            leavingPicker();
            refreshPicker();
            return;
        }
        leavingPicker();
        OrphanProvider.remember(parent, server, local.known.localFingerprint());
        minecraft.setScreen(new ManagerScreen(this, local.known.name(), AccountPicker.UNBOUND));
    }

    private void openLocal(LocalAuthPopup.Action action) {
        leavingPicker();
        showOver(this, new LocalAuthScreen(this, server, local, action));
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
        leavingPicker();
        showOver(this, new ProxyScreen(this, target));
    }

    private void updateFooter(PickerPopup popup, boolean lacksChatKey) {
        if (storageError != null || ClientAccounts.unavailable()) {
            popup.status(storageError != null ? storageError : "Cannot open WA account store.", DANGER, null);
            return;
        }
        if (inactiveProfile != null) {
            String key = "wawelauth.gui.server_picker.launcher_required";
            popup.status(get(key), DANGER, get(key + ".detail", inactiveProfile));
            return;
        }
        if (ClientAccounts.missing(server)) {
            popup.status("Saved account unavailable. Choose again.", WARNING, null);
            return;
        }
        var notice = chat.notice(lacksChatKey);
        if (notice == ChatPolicy.Notice.NONE) {
            popup.status(bound, 0xFF55FF55, null);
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
        if (row == null || !picker.isOpen()) return;
        if (!originalAddress.equals(server.ip)) {
            back();
            return;
        }
        long current = ClientAccounts.bindingId(server);
        var store = ClientAccounts.store();
        var account = AccountSelection.choose(store, picker, row, current, login);
        if (account == null) {
            reloadChanged();
            return;
        }
        if (!ClientAccounts.available(account)) {
            storageError = null;
            inactiveProfile = account.name;
            refreshPicker();
            return;
        }
        ((ServerBinding.Entry) server).wawelauth$setBinding(ServerBinding.of(server, account));
        if (!server.isLan() && parent instanceof JoinMultiplayerScreen screen) screen.getServers().save();
        storageError = null;
        inactiveProfile = null;
        if (target == AccountPicker.Target.JOIN) {
            var live = AccountSelection.row(store.manager.getAccount(row.id), null);
            picker.resumeJoin(live, ClientAccounts.bindingId(server), this::reloadChanged, join);
            return;
        }
        if (!login) {
            back();
            return;
        }
        bound = get("wawelauth.gui.server_picker.status.bound", row.name);
        refreshPicker();
    }

    private void reloadChanged() {
        storageError = "Account changed. Select it again.";
        refreshPicker();
    }

    private void refreshPicker() {
        if (minecraft.screen == this) rebuildWidgets();
        else returnTo(this);
    }
}
