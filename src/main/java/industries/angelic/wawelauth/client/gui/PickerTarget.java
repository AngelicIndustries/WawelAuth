package industries.angelic.wawelauth.client.gui;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.util.EnumChatFormatting;

import cpw.mods.fml.client.FMLClientHandler;
import industries.angelic.angellib.util.GuiText;
import industries.angelic.wawelauth.client.picker.AccountPicker;
import industries.angelic.wawelauth.client.picker.AccountPicker.Row;
import industries.angelic.wawelauth.client.picker.AccountPicker.Target;
import industries.angelic.wawelauth.client.picker.ServerLoginBinding;
import industries.angelic.wawelauth.client.picker.ServerSignIns;
import industries.angelic.wawelauth.wawelclient.AccountActionPolicy;
import industries.angelic.wawelauth.wawelclient.AccountManager;
import industries.angelic.wawelauth.wawelclient.IServerDataExt;
import industries.angelic.wawelauth.wawelclient.NewWorldAccount;
import industries.angelic.wawelauth.wawelclient.ServerBindingPersistence;
import industries.angelic.wawelauth.wawelclient.ServerCapabilities;
import industries.angelic.wawelauth.wawelclient.ServerLoginProfile;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.WorldAuthSettings;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;

/** Minecraft objects and storage for one picker opening. Shared by any 1.7.10 renderer. */
final class PickerTarget {

    enum Dialog {
        PROXY,
        LAN
    }

    final ServerData server;
    final ServerCapabilities localAuth;
    final boolean showLocalActions;
    final boolean localAvailable;
    private final String localProviderName;
    final AccountActions localActions;
    final boolean canEditServerLogin;
    private final ServerLoginProfile loginProfile;
    private ServerLoginBinding legacyReminder;
    private ServerSignIns signIns;
    private boolean loginSaveFailed;
    private final String worldName;
    final File worldDirectory;
    final AccountPicker picker;
    private final GuiScreen parent;
    private final String address;
    private final String folder;

    static PickerTarget server(ServerData server) {
        return new PickerTarget(Target.SERVER, server, null, null, null);
    }

    static PickerTarget join(GuiScreen parent, ServerData server) {
        return new PickerTarget(Target.JOIN, server, parent, null, null);
    }

    static PickerTarget world(String folder, String name) {
        return new PickerTarget(folder == null ? Target.NEW_WORLD : Target.WORLD, null, null, folder, name);
    }

    private PickerTarget(Target target, ServerData server, GuiScreen parent, String folder, String name) {
        this.server = server;
        this.address = server != null ? server.serverIP : null;
        this.parent = parent;
        loginProfile = ServerBindingPersistence.isSavedEntry(server)
            ? ServerLoginProfile.selected((IServerDataExt) server)
            : null;
        canEditServerLogin = loginProfile != null && loginProfile.key != null;
        if (canEditServerLogin) {
            IServerDataExt ext = (IServerDataExt) server;
            legacyReminder = ext.getWawelServerLogin();
            signIns = ext.getWawelSignIns();
        }
        this.folder = folder;
        this.worldName = name == null ? folder : name;
        this.worldDirectory = folder == null ? null : WorldAuthSettings.worldDirectory(folder);
        WawelClient client = WawelClient.instance();
        localAuth = server == null ? null : ServerBindingPersistence.getEffectiveLocalAuthCapabilities(server);
        ServerCapabilities ping = server == null ? null : ((IServerDataExt) server).getWawelCapabilities();
        showLocalActions = showLocalControls() && ping != null && ping.isWawelAuthAdvertised();
        localAvailable = AccountNavigator.localAuthAvailable(localAuth);
        ClientProvider existing = localAvailable && client != null ? client.getLocalAuthProviderResolver()
            .findExisting(localAuth) : null;
        localProviderName = existing == null ? null : existing.getName();
        localActions = showLocalActions && localAvailable && client != null
            ? AccountActionPolicy.forServer(localAuth, existing)
            : AccountActions.UNSUPPORTED;

        AccountManager manager = client == null ? null : client.getAccountManager();
        List<Row> rows = new ArrayList<>();
        if (manager != null) {
            for (ClientAccount account : manager.listAccounts()) {
                AccountStatus cached = manager.getAccountStatus(account.getId());
                rows.add(row(account, cached));
            }
        }
        picker = new AccountPicker(target, binding(manager), rows);
    }

    String accountLabel(Row row, int width) {
        String name = GuiText.ellipsizeToPixelWidth(row.name == null ? "?" : row.name, width);
        return row.isLocalTo(localProviderName)
            ? EnumChatFormatting.LIGHT_PURPLE.toString() + EnumChatFormatting.ITALIC + name
            : name;
    }

    String serverLoginLabel() {
        if (loginSaveFailed) return GuiText.tr("wawelauth.gui.server_login.failed");
        return GuiText
            .tr("wawelauth.gui.server_login." + signIns.mode(loginProfile.key, legacyReminder).id, loginProfile.name);
    }

    String serverLoginTooltip() {
        return GuiText.tr("wawelauth.gui.server_login.tooltip", loginProfile.name);
    }

    void cycleServerLogin() {
        if (!picker.isOpen() || !canEditServerLogin) return;
        ServerLoginProfile current = ServerLoginProfile.selected((IServerDataExt) server);
        ServerSignIns.Mode mode = signIns.mode(loginProfile.key, legacyReminder)
            .next();
        ServerSignIns next = signIns.with(address, loginProfile.key, mode);
        loginSaveFailed = current == null || !loginProfile.key.equals(current.key)
            || !Objects.equals(address, server.serverIP)
            || !ServerBindingPersistence.saveSignIns(server, signIns, legacyReminder, next, null);
        if (!loginSaveFailed) {
            signIns = next;
            legacyReminder = null;
        }
    }

    boolean showLocalControls() {
        return localAuth != null && localAuth.isLocalAuthSupported();
    }

    void resolveLocalProvider(Consumer<ClientProvider> result) {
        WawelClient client = WawelClient.instance();
        if (!showLocalActions || !localAvailable || !picker.isOpen() || client == null) return;
        AccountPicker.Request request = picker.beginRequest();
        ClientProvider existing = client.getLocalAuthProviderResolver()
            .findExisting(localAuth);
        if (existing != null) {
            result.accept(existing);
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        CompletableFuture.supplyAsync(
            () -> client.getLocalAuthProviderResolver()
                .resolveOrCreate(localAuth))
            .whenCompleteAsync(
                (provider, error) -> {
                    if (picker.isCurrent(request) && client == WawelClient.instance()) result.accept(provider);
                },
                task -> mc.func_152344_a(task));
    }

    boolean matchesLocalProvider(ClientProvider provider) {
        WawelClient client = WawelClient.instance();
        if (client == null || !Objects.equals(address, server.serverIP)) return false;
        ServerCapabilities live = ServerBindingPersistence.getEffectiveLocalAuthCapabilities(server);
        if (!Objects.equals(localAuth.getLocalAuthPublicKeyFingerprint(), live.getLocalAuthPublicKeyFingerprint())
            || !Objects.equals(localAuth.getLocalAuthApiRoot(), live.getLocalAuthApiRoot())) return false;
        ClientProvider current = client.getLocalAuthProviderResolver()
            .findExisting(live);
        return current != null && provider.getName()
            .equals(current.getName()) && Objects.equals(provider.getAuthServerUrl(), current.getAuthServerUrl());
    }

    boolean matchesRegistration(ClientProvider provider) {
        if (!localActions.canRegister() || !matchesLocalProvider(provider)) return false;
        ServerCapabilities ping = ((IServerDataExt) server).getWawelCapabilities();
        if (ping == null || !ping.isWawelAuthAdvertised()) return false;
        AccountActions live = AccountActionPolicy.forServer(ping, provider);
        return live.canRegister() && live.requiresInvite() == localActions.requiresInvite();
    }

    String title() {
        if (picker.target.isWorld()) {
            String name = picker.target == Target.NEW_WORLD && worldName != null ? worldName.trim() : worldName;
            return name == null || name.isEmpty() ? GuiText.tr("wawelauth.gui.new_world.title")
                : GuiText.tr("wawelauth.gui.world_picker.title", name);
        }
        if (server == null) return GuiText.tr("wawelauth.gui.common.no_server_selected");
        return GuiText.tr(
            picker.target == Target.JOIN ? "wawelauth.gui.server_picker.join_title"
                : "wawelauth.gui.server_picker.title",
            server.serverName != null ? server.serverName : GuiText.tr("wawelauth.gui.common.server"));
    }

    String automaticLabel() {
        WorldAuthSettings.WorldAccount fallback = WorldAuthSettings
            .fallbackAccount(worldDirectory, WawelClient.instance());
        if (fallback == null || fallback.account.getProfileName() == null) {
            return GuiText.tr("wawelauth.gui.common.no_account_selected");
        }
        return GuiText.tr(
            fallback.source == WorldAuthSettings.AccountSource.DEFAULT ? "wawelauth.gui.world_picker.default"
                : "wawelauth.gui.singleplayer_picker.automatic",
            fallback.account.getProfileName());
    }

    PickerTarget refresh() {
        return new PickerTarget(picker.target, server, parent, folder, worldName);
    }

    private long binding(AccountManager manager) {
        if (server != null) return ((IServerDataExt) server).getWawelAccountId();
        if (manager == null) return -1L;
        ClientAccount account = worldDirectory == null ? NewWorldAccount.get(manager)
            : WorldAuthSettings.account(worldDirectory, manager);
        return account == null ? -1L : account.getId();
    }

    static Row row(ClientAccount account, AccountStatus cached) {
        if (account == null) return null;
        return new Row(
            account.getId(),
            account.getProviderName(),
            ProviderDisplayName.displayName(account.getProviderName()),
            account.getProfileUuid(),
            account.getProfileName(),
            cached != null ? cached : account.getStatus());
    }

    void select(Row selected, boolean fromLogin, Runnable close, Consumer<Runnable> transition) {
        switch (apply(selected, fromLogin)) {
            case IGNORE:
                return;
            case RELOAD:
                transition.accept(() -> reopen(null));
                return;
            case SAVE_AND_JOIN:
                transition.accept(() -> resumeJoin(selected));
                return;
            case SAVE_AND_SHOW_BOUND:
                String message = GuiText
                    .tr("wawelauth.gui.server_picker.status.bound", selected.name != null ? selected.name : "?");
                transition.accept(() -> reopen(message));
                return;
            case SAVE:
                close.run();
        }
    }

    private AccountPicker.Effect apply(Row selected, boolean fromLogin) {
        WawelClient client = WawelClient.instance();
        if (client == null
            || (!picker.target.isWorld() && (server == null || !Objects.equals(address, server.serverIP)))) {
            picker.cancel();
            return AccountPicker.Effect.IGNORE;
        }
        AccountManager manager = client.getAccountManager();
        ClientAccount current = selected == null ? null : manager.getAccount(selected.id);
        AccountPicker.Effect effect = picker.select(selected, row(current, null), binding(manager), fromLogin);
        if (effect == AccountPicker.Effect.IGNORE || effect == AccountPicker.Effect.RELOAD) return effect;
        if (picker.target == Target.NEW_WORLD) {
            if (current == null) NewWorldAccount.reset();
            else NewWorldAccount.set(current);
        } else if (picker.target == Target.WORLD) {
            WorldAuthSettings.setAccount(worldDirectory, current);
        } else {
            IServerDataExt ext = (IServerDataExt) server;
            ext.setWawelAccountId(current.getId());
            ext.setWawelProviderName(current.getProviderName());
            ServerBindingPersistence.markServerBindingOrigin(server);
            ServerBindingPersistence.persistServerSelection(server);
        }
        return effect;
    }

    private void reopen(String message) {
        if (picker.target == Target.JOIN) AccountNavigator.openForJoin(parent, server, message);
        else if (picker.target.isWorld()) AccountNavigator.openForWorld(folder, worldName);
        else AccountNavigator.openPicker(server, message);
    }

    private void resumeJoin(Row selected) {
        WawelClient client = WawelClient.instance();
        if (client == null || !Objects.equals(address, server.serverIP)) return;
        AccountManager manager = client.getAccountManager();
        picker.resumeJoin(
            row(manager.getAccount(selected.id), null),
            binding(manager),
            () -> reopen(null),
            () -> FMLClientHandler.instance()
                .connectToServer(parent, server));
    }
}
