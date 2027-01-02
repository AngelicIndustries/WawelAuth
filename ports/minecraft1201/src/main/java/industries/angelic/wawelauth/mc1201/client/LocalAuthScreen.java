package industries.angelic.wawelauth.mc1201.client;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import industries.angelic.wawelauth.client.gui.LocalAuthPopup;
import industries.angelic.wawelauth.client.gui.LocalAuthPopup.Action;
import industries.angelic.wawelauth.wawelclient.LocalProviderTrust;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilRequestException;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;
import net.minecraft.Util;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;

final class LocalAuthScreen extends SharedPopupScreen implements LocalAuthPopup.Host {
    private final PickerScreen picker;
    private final ServerData server;
    private final String address;
    private final LocalProviderTrust offer;
    private final LocalAuthPopup popup;

    LocalAuthScreen(PickerScreen picker, ServerData server, LocalProviderTrust offer, Action action) {
        super(Component.translatable("wawelauth.gui.local_auth.title", server.ip));
        this.picker = picker;
        this.server = server;
        this.address = server.ip;
        this.offer = offer;
        this.popup = new LocalAuthPopup(address, offer, action, this);
    }

    @Override protected LocalAuthPopup createView() { return popup; }
    @Override public void cancel() { returnTo(picker); }
    @Override public void execute(Runnable task) { minecraft.execute(task); }
    @Override public void copy(String fingerprint) { minecraft.keyboardHandler.setClipboard(fingerprint); }
    @Override public boolean active() { return minecraft.screen == this && address.equals(server.ip); }

    @Override public boolean mouseClicked(double x, double y, int button) {
        return button == 0 && popup.copy((int) x, (int) y) || super.mouseClicked(x, y, button);
    }

    @Override public TrustedProvider accept(LocalProviderTrust.Verified verified) {
        var provider = verified.accept();
        OrphanProvider.remember(picker.parent, server, provider.localFingerprint());
        return provider;
    }

    @Override public void open(Action action, TrustedProvider target, AccountActions actions) {
        java.util.function.BooleanSupplier current =
            () -> address.equals(server.ip) && offer.current(ClientAccounts.store(), target);
        if (!current.getAsBoolean()) cancel();
        else if (action == Action.REVIEW)
            minecraft.setScreen(new ManagerScreen(picker, target.name(), -1L));
        else if (action == Action.REGISTER)
            showOver(picker, new RegistrationScreen(picker, target, actions, current, picker::loginFinished));
        else ClientAccounts.openLogin(picker, target, "", picker::loginFinished);
    }

    @Override public CompletableFuture<LocalProviderTrust.Verified> verify() {
        var route = ServerProxy.settings(server);
        var store = ClientAccounts.store();
        return CompletableFuture.supplyAsync(() -> {
            try {
                return offer.verify(store, Discovery.query(address, route).providers());
            } catch (IOException | YggdrasilRequestException e) {
                throw new CompletionException(e);
            }
        }, Util.ioPool());
    }
}
