package industries.angelic.wawelauth.client.gui;

import java.io.File;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.multiplayer.ServerData;

import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.wawelclient.AccountLogins;
import industries.angelic.wawelauth.wawelclient.ProviderForms;
import industries.angelic.wawelauth.wawelclient.ServerBindingPersistence;
import industries.angelic.wawelauth.wawelclient.ServerCapabilities;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;

/** 1.7.10 account screen entry points. Keep renderer construction and screen stack details here. */
public final class AccountNavigator {

    private AccountNavigator() {}

    public static void dropTexture(File image) {
        GuiScreen screen = Minecraft.getMinecraft().currentScreen;
        if (screen instanceof StandaloneAccountManagerScreen manager) manager.openTextures(image);
        else if (screen instanceof StandaloneTextureScreen editor) editor.offer(image);
    }

    public static void openAccounts() {
        openForProvider(null, -1L);
    }

    public static void openForProvider(String providerName, long accountId) {
        Minecraft mc = Minecraft.getMinecraft();
        mc.displayGuiScreen(new StandaloneAccountManagerScreen(mc.currentScreen, providerName, accountId));
    }

    /** The manager uses the current screen as parent. Restore the manager's caller before reopening it. */
    static Runnable returnToManager(GuiScreen parent, String provider, long accountId) {
        return () -> {
            Minecraft.getMinecraft()
                .displayGuiScreen(parent);
            openForProvider(provider, accountId);
        };
    }

    /** A null subject opens Add. Settings may belong to a row other than the selected account. */
    static void openProviderForm(GuiScreen parent, ClientProvider subject, String selected, long accountId) {
        WawelClient client = WawelClient.instance();
        if (client == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        ProviderForms forms = new ProviderForms(
            client.getProviderRegistry(),
            () -> WawelClient.instance() == client ? client.getProviderRegistry() : null);
        if (subject == null) {
            mc.displayGuiScreen(new VanillaAddProviderScreen(forms, added -> {
                mc.displayGuiScreen(parent);
                if (added == null) openForProvider(selected, accountId);
                else openForProvider(added, -1L);
            }));
        } else {
            boolean editingSelected = subject.getName()
                .equals(selected);
            mc.displayGuiScreen(
                new VanillaProviderSettingsScreen(
                    forms.edit(subject),
                    ProviderForms.address(subject),
                    (name, proxy) -> {
                        String next = editingSelected ? name : selected;
                        long id = editingSelected && name == null ? -1L : accountId;
                        Runnable back = returnToManager(parent, next, id);
                        if (proxy && name != null) mc.displayGuiScreen(StandaloneProxyScreen.provider(name, back));
                        else back.run();
                    }));
        }
    }

    public static void openForLocalAuth(ServerData serverData) {
        ServerCapabilities capabilities = ServerBindingPersistence.getEffectiveLocalAuthCapabilities(serverData);
        WawelClient client = WawelClient.instance();
        if (client != null && localAuthAvailable(capabilities)) {
            try {
                ClientProvider provider = client.getLocalAuthProviderResolver()
                    .resolveOrCreate(capabilities);
                if (provider != null && notBlank(provider.getName())) {
                    openForProvider(provider.getName(), -1L);
                    return;
                }
            } catch (Exception e) {
                WawelAuth.LOG.warn("Failed to resolve local auth provider: {}", e.getMessage());
            }
        }
        openAccounts();
    }

    static boolean localAuthAvailable(ServerCapabilities capabilities) {
        return capabilities != null && capabilities.isLocalAuthSupported()
            && notBlank(capabilities.getLocalAuthApiRoot())
            && notBlank(capabilities.getLocalAuthPublicKeyFingerprint());
    }

    private static boolean notBlank(String value) {
        return value != null && !value.trim()
            .isEmpty();
    }

    public static void openPicker(ServerData server) {
        openPicker(server, null);
    }

    static void openPicker(ServerData server, String status) {
        showPicker(PickerTarget.server(server), status);
    }

    public static void openForJoin(GuiScreen parent, ServerData server) {
        openForJoin(parent, server, null);
    }

    static void openForJoin(GuiScreen parent, ServerData server, String status) {
        showPicker(PickerTarget.join(parent, server), status);
    }

    public static void openForWorld(String folder, String name) {
        showPicker(PickerTarget.world(folder, name), null);
    }

    private static void showPicker(PickerTarget target, String status) {
        Minecraft mc = Minecraft.getMinecraft();
        mc.displayGuiScreen(new VanillaAccountPickerScreen(mc.currentScreen, target, status));
    }

    static void openVanillaForm(GuiScreen parent, PickerTarget target, ClientProvider provider, boolean register) {
        if (!register) {
            openVanillaLogin(parent, target, provider, null);
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        Runnable back = () -> mc.displayGuiScreen(new VanillaAccountPickerScreen(parent, target.refresh(), null));
        if (!target.matchesRegistration(provider)) {
            back.run();
            return;
        }
        mc.displayGuiScreen(
            new VanillaRegistrationScreen(
                provider.getName(),
                target.localActions,
                WawelClient.instance()
                    .getAccountManager()::register,
                () -> target.matchesRegistration(provider),
                username -> {
                    if (username == null || !target.matchesLocalProvider(provider)) back.run();
                    else openVanillaLogin(parent, target, provider, username);
                }));
    }

    private static void openVanillaLogin(GuiScreen parent, PickerTarget target, ClientProvider provider,
        String registered) {
        Minecraft mc = Minecraft.getMinecraft();
        AccountLogins logins = new AccountLogins(
            WawelClient.instance()
                .getAccountManager());
        Runnable close = () -> mc.displayGuiScreen(parent);
        String name = provider.getName();
        mc.displayGuiScreen(
            new VanillaLoginScreen(name, registered, logins, () -> target.matchesLocalProvider(provider), id -> {
                ClientAccount account = id == null ? null : logins.resolve(name, id);
                if (account == null || !target.matchesLocalProvider(provider)) {
                    mc.displayGuiScreen(new VanillaAccountPickerScreen(parent, target.refresh(), null));
                    return;
                }
                target.select(PickerTarget.row(account, null), true, close, reopen -> {
                    close.run();
                    reopen.run();
                });
            }));
    }

    static void openDialog(PickerTarget target, PickerTarget.Dialog dialog) {
        Minecraft mc = Minecraft.getMinecraft();
        GuiScreen parent = mc.currentScreen instanceof VanillaAccountPickerScreen picker ? picker.parentScreen()
            : mc.currentScreen;
        Runnable back = () -> mc.displayGuiScreen(new VanillaAccountPickerScreen(parent, target.refresh(), null));
        if (dialog == PickerTarget.Dialog.PROXY && target.server != null) {
            mc.displayGuiScreen(StandaloneProxyScreen.server(target.server, back));
        } else if (dialog == PickerTarget.Dialog.LAN && target.worldDirectory != null) {
            mc.displayGuiScreen(new StandaloneLanScreen(target.worldDirectory, back));
        } else {
            back.run();
        }
    }

    public static void openLanAccess(File directory) {
        if (directory == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        GuiScreen parent = mc.currentScreen;
        mc.displayGuiScreen(new StandaloneLanScreen(directory, () -> mc.displayGuiScreen(parent)));
    }

    public static void confirmProviderRemoval(GuiScreen parent, String provider, String title, String subtitle,
        String hint) {
        Minecraft.getMinecraft()
            .displayGuiScreen(StandaloneConfirmScreen.removeProvider(parent, provider, title, subtitle, hint));
    }
}
