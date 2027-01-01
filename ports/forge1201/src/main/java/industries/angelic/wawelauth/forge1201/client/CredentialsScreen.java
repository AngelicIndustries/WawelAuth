package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.ManagerPanel.*;
import static net.minecraft.client.resources.language.I18n.get;

import industries.angelic.wawelauth.client.gui.CredentialsPopup;
import industries.angelic.wawelauth.client.gui.ManagerPanel;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;
import net.minecraft.client.Minecraft;

final class CredentialsScreen extends FormScreen {
    private final ManagerScreen owner;
    private final ManagerPanel panel;
    private final AccountActions actions;

    static void open(ManagerScreen owner, ManagerPanel panel, AccountActions actions) {
        if (actions.canChangePassword() || actions.canDeleteAccount())
            Minecraft.getInstance().setScreen(new CredentialsScreen(owner, panel, actions));
        else if (actions.canManageFactors()) factors(owner, panel);
    }

    private static void factors(ManagerScreen owner, ManagerPanel panel) {
        if (!owner.current(panel)) owner.reopen(panel.providerName(), -1);
        else Minecraft.getInstance().setScreen(new FactorScreen(owner, panel.account(),
            ClientAccounts.store().manager.factors(panel.account())));
    }

    private CredentialsScreen(ManagerScreen owner, ManagerPanel panel, AccountActions actions) {
        super(get(MANAGER + "credentials"));
        this.owner = owner;
        this.panel = panel;
        this.actions = actions;
    }

    @Override protected CredentialsPopup form() {
        var manager = ClientAccounts.store().manager;
        long id = panel.accountId();
        return new CredentialsPopup(this, panel.providerName(), panel.name(), actions, minecraft,
            () -> owner.current(panel),
            (password, next, code) -> manager.changePassword(id, password, next, code),
            (password, code) -> manager.deleteWawelAuthAccount(id, password, code),
            () -> factors(owner, panel), () -> minecraft.setScreen(owner),
            () -> owner.reopen(panel.providerName(), -1));
    }
}
