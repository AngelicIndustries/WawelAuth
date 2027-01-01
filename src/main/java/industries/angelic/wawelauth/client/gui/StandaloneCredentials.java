package industries.angelic.wawelauth.client.gui;

import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.LongConsumer;

import net.minecraft.client.Minecraft;

import industries.angelic.wawelauth.wawelclient.ServerBindingPersistence;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;

final class StandaloneCredentials extends LegacyFormScreen {

    private final Function<FormPopup.Host, CredentialsPopup> create;

    static void open(ManagerPanel panel, AccountActions actions, BooleanSupplier provider, LongConsumer reopen) {
        if (!actions.canManageCredentials()) return;
        var manager = WawelClient.instance()
            .getAccountManager();
        var game = Minecraft.getMinecraft();
        var account = panel.account();
        long id = panel.accountId();
        BooleanSupplier current = () -> provider.getAsBoolean()
            && ManagerPanel.sameAccount(account, manager.getAccount(id));
        Runnable back = () -> reopen.accept(id);
        Runnable factors = () -> game.displayGuiScreen(new FactorScreen(account, manager.factors(account), back));
        if (!current.getAsBoolean()) reopen.accept(-1);
        else if (!actions.canChangePassword() && !actions.canDeleteAccount()) factors.run();
        else game.displayGuiScreen(
            new StandaloneCredentials(
                host -> new CredentialsPopup(
                    host,
                    panel.providerName(),
                    panel.name(),
                    actions,
                    task -> game.func_152344_a(task),
                    current,
                    (password, next, code) -> manager.changePassword(id, password, next, code),
                    (password, code) -> manager.deleteWawelAuthAccount(id, password, code)
                        .thenRun(() -> ServerBindingPersistence.clearMissingAccountBindings(manager)),
                    factors,
                    back,
                    () -> reopen.accept(-1))));
    }

    private StandaloneCredentials(Function<FormPopup.Host, CredentialsPopup> factory) {
        create = factory;
    }

    @Override
    protected CredentialsPopup form() {
        return create.apply(this);
    }
}
