package industries.angelic.wawelauth.client.gui;

import java.io.File;
import java.util.Objects;
import java.util.function.Consumer;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.multiplayer.ServerData;

import cpw.mods.fml.client.FMLClientHandler;
import industries.angelic.wawelauth.client.picker.AccountPicker;
import industries.angelic.wawelauth.client.picker.AccountPicker.Row;
import industries.angelic.wawelauth.client.picker.AccountPicker.Target;
import industries.angelic.wawelauth.client.picker.ManualServerLogin;
import industries.angelic.wawelauth.client.picker.ServerLoginBinding;
import industries.angelic.wawelauth.client.picker.ServerLoginBinding.Assistance;
import industries.angelic.wawelauth.wawelclient.AccountActionPolicy;
import industries.angelic.wawelauth.wawelclient.AccountManager;
import industries.angelic.wawelauth.wawelclient.AccountSelection;
import industries.angelic.wawelauth.wawelclient.IServerDataExt;
import industries.angelic.wawelauth.wawelclient.LegacyWorldAccounts;
import industries.angelic.wawelauth.wawelclient.LocalProviderTrust;
import industries.angelic.wawelauth.wawelclient.NewWorldAccount;
import industries.angelic.wawelauth.wawelclient.ServerBindingPersistence;
import industries.angelic.wawelauth.wawelclient.ServerCapabilities;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.WorldChoice;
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
    final LocalProviderTrust localOffer;
    final ClientProvider localProvider;
    final AccountActions localActions;
    final boolean canEditServerLogin;
    private ServerLoginBinding serverLogin;
    private boolean loginSaveFailed;
    private final String worldName;
    final File worldDirectory;
    private final WorldChoice world;
    final AccountPicker picker;
    private final GuiScreen parent;
    final String address;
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
        canEditServerLogin = ServerBindingPersistence.isSavedEntry(server);
        if (canEditServerLogin) serverLogin = ((IServerDataExt) server).getWawelServerLogin();
        this.folder = folder;
        this.worldName = name == null ? folder : name;
        this.worldDirectory = folder == null ? null : LegacyWorldAccounts.worldDirectory(folder);
        world = !target.isWorld() ? null : folder == null ? NewWorldAccount.choice() : new WorldChoice(worldDirectory);
        WawelClient client = WawelClient.instance();
        localAuth = server == null ? null : ServerBindingPersistence.getEffectiveLocalAuthCapabilities(server);
        ServerCapabilities ping = server == null ? null : ((IServerDataExt) server).getWawelCapabilities();
        localOffer = client == null ? null : LocalProviderTrust.inspect(client.getAccountStore(), ping);
        TrustedProvider known = localOffer != null ? localOffer.known
            : client == null ? null : LocalProviderTrust.saved(client.getAccountStore(), localAuth);
        localProvider = known == null ? null
            : client.getProviderRegistry()
                .getProvider(known.name());
        localAvailable = localOffer != null || localProvider != null;
        showLocalActions = localAvailable && ping != null
            && ping.isWawelAuthAdvertised()
            && ping.isLocalAuthSupported()
            && (localOffer == null || !localOffer.conflict);
        localActions = showLocalActions ? AccountActionPolicy.forServer(localAuth, localProvider)
            : AccountActions.UNSUPPORTED;

        AccountManager manager = client == null ? null : client.getAccountManager();
        picker = world != null ? world.open(manager)
            : AccountSelection.allAccounts(
                manager,
                target,
                server == null ? AccountPicker.UNBOUND : ((IServerDataExt) server).getWawelAccountId());
    }

    String serverLoginKey() {
        if (loginSaveFailed) return "wawelauth.gui.server_login.failed";
        ManualServerLogin reminder = ManualServerLogin.current(serverLogin, address);
        if (reminder != ManualServerLogin.OFF) return reminder.labelKey;
        return "wawelauth.gui.server_login." + Assistance.current(serverLogin, address).id;
    }

    void cycleServerLogin() {
        if (!picker.isOpen() || !canEditServerLogin) return;
        Assistance mode = ManualServerLogin.current(serverLogin, address) == ManualServerLogin.OFF
            ? Assistance.current(serverLogin, address)
                .next()
            : Assistance.AUTO;
        ServerLoginBinding next = mode.bind(address);
        loginSaveFailed = !Objects.equals(address, server.serverIP)
            || !ServerBindingPersistence.saveServerLogin(server, serverLogin, next);
        if (!loginSaveFailed) serverLogin = next;
    }

    boolean showLocalControls() {
        return localAuth != null && localAuth.isLocalAuthSupported();
    }

    boolean matchesLocalProvider(ClientProvider provider) {
        WawelClient client = WawelClient.instance();
        if (client == null || provider == null || !Objects.equals(address, server.serverIP)) return false;
        ServerCapabilities live = ServerBindingPersistence.getEffectiveLocalAuthCapabilities(server);
        if (!Objects.equals(localAuth.getLocalAuthPublicKeyFingerprint(), live.getLocalAuthPublicKeyFingerprint())
            || !Objects.equals(localAuth.getLocalAuthApiRoot(), live.getLocalAuthApiRoot())) return false;
        return LocalProviderTrust.matchesSaved(client.getAccountStore(), live, provider);
    }

    boolean matchesRegistration(ClientProvider provider) {
        if (!localActions.canRegister() || !matchesLocalProvider(provider)) return false;
        ServerCapabilities ping = ((IServerDataExt) server).getWawelCapabilities();
        if (ping == null || !ping.isWawelAuthAdvertised()) return false;
        AccountActions live = AccountActionPolicy.forServer(ping, provider);
        return live.canRegister() && live.requiresInvite() == localActions.requiresInvite();
    }

    String worldTitle() {
        String name = picker.target == Target.NEW_WORLD && worldName != null ? worldName.trim() : worldName;
        return name == null || name.isEmpty() ? GuiText.tr("wawelauth.gui.new_world.title")
            : GuiText.tr("wawelauth.gui.world_picker.title", name);
    }

    PickerTarget refresh() {
        return new PickerTarget(picker.target, server, parent, folder, worldName);
    }

    static Row row(ClientAccount account, AccountStatus cached) {
        return AccountSelection.row(account, cached);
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
        if (world != null) {
            if (fromLogin) return AccountPicker.Effect.IGNORE;
            WorldRowIcons.forgetAccounts();
            return world.apply(manager, picker, selected);
        }
        ClientAccount current = selected == null ? null : manager.getAccount(selected.id);
        IServerDataExt ext = (IServerDataExt) server;
        AccountPicker.Effect effect = picker.select(selected, row(current, null), ext.getWawelAccountId(), fromLogin);
        if (!effect.saves()) return effect;
        ext.setWawelAccountId(current.getId());
        ext.setWawelProviderName(current.getProviderName());
        ServerBindingPersistence.markServerBindingOrigin(server);
        if (ServerBindingPersistence.isSavedEntry(server)) ServerBindingPersistence.persistServerSelection(server);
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
            selected == null ? null : row(manager.getAccount(selected.id), null),
            ((IServerDataExt) server).getWawelAccountId(),
            () -> reopen(null),
            () -> FMLClientHandler.instance()
                .connectToServer(parent, server));
    }
}
