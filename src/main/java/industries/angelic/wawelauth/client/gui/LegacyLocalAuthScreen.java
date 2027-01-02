package industries.angelic.wawelauth.client.gui;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import net.minecraft.client.gui.GuiScreen;

import industries.angelic.wawelauth.client.gui.LocalAuthPopup.Action;
import industries.angelic.wawelauth.wawelclient.IServerDataExt;
import industries.angelic.wawelauth.wawelclient.LocalProviderTrust;
import industries.angelic.wawelauth.wawelclient.ServerCapabilities;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilRequestException;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;

/** Legacy ping state belongs to the selected server entry. Never use its persisted fallback for a trust decision. */
final class LegacyLocalAuthScreen extends LegacyPopupScreen implements LocalAuthPopup.Host {

    private final GuiScreen parent;
    private final PickerTarget target;
    private final LocalProviderTrust offer;
    private final LocalAuthPopup popup;
    private final WawelClient client = WawelClient.instance();

    LegacyLocalAuthScreen(GuiScreen parent, PickerTarget target, LocalProviderTrust offer, Action action) {
        this.parent = parent;
        this.target = target;
        this.offer = offer;
        popup = new LocalAuthPopup(target.address, offer, action, this);
    }

    @Override
    protected LocalAuthPopup createView() {
        return popup;
    }

    @Override
    public void cancel() {
        mc.displayGuiScreen(new VanillaAccountPickerScreen(parent, target.refresh(), null));
    }

    @Override
    public void execute(Runnable task) {
        mc.func_152344_a(task);
    }

    @Override
    public void copy(String fingerprint) {
        GuiScreen.setClipboardString(fingerprint);
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (button == 0 && popup.copy(x, y)) return;
        super.mouseClicked(x, y, button);
    }

    @Override
    public boolean active() {
        return mc.currentScreen == this && client == WawelClient.instance()
            && target.address.equals(target.server.serverIP);
    }

    private ServerCapabilities ping() {
        return ((IServerDataExt) target.server).getWawelCapabilities();
    }

    @Override
    public CompletableFuture<LocalProviderTrust.Verified> verify() {
        ServerCapabilities live = ping();
        return CompletableFuture.supplyAsync(() -> {
            try {
                return offer.verify(client.getAccountStore(), live);
            } catch (IOException | YggdrasilRequestException e) {
                throw new CompletionException(e);
            }
        });
    }

    @Override
    public TrustedProvider accept(LocalProviderTrust.Verified verified) {
        if (!offer.stillOffered(client.getAccountStore(), ping()))
            throw new IllegalStateException("Local provider changed");
        return verified.accept();
    }

    @Override
    public void open(Action action, TrustedProvider provider, AccountActions actions) {
        PickerTarget current = target.refresh();
        boolean register = action == Action.REGISTER;
        if (!offer.current(client.getAccountStore(), provider) || !current.matchesLocalProvider(current.localProvider)
            || !provider.name()
                .equals(current.localProvider.getName())
            || !current.showLocalActions
            || register && (!current.localActions.canRegister()
                || current.localActions.requiresInvite() != actions.requiresInvite())) {
            cancel();
            return;
        }
        if (action == Action.REVIEW) {
            mc.displayGuiScreen(
                new StandaloneAccountManagerScreen(
                    new VanillaAccountPickerScreen(parent, current, null),
                    provider.name(),
                    -1L));
        } else AccountNavigator.openVanillaForm(parent, current, current.localProvider, register);
    }
}
