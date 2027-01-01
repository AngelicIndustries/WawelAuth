package industries.angelic.wawelauth.forge1201.client;

import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import java.util.function.Supplier;

import industries.angelic.wawelauth.client.gui.ManagerPanel;
import industries.angelic.wawelauth.client.gui.ProviderDisplayName;
import industries.angelic.wawelauth.client.gui.RegistrationPopup;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;

final class RegistrationScreen extends FormScreen {
    private final Supplier<RegistrationPopup> create;

    RegistrationScreen(ManagerScreen owner, ManagerPanel panel, TrustedProvider target, AccountActions actions) {
        this(owner, target, actions, () -> panel.current(ClientAccounts.store().registry.getProvider(panel.providerName())),
            id -> owner.reopen(target.name(), id));
    }

    RegistrationScreen(Screen owner, TrustedProvider target, AccountActions actions, BooleanSupplier current,
                       LongConsumer result) {
        super(I18n.get("wawelauth.gui.register.title", ProviderDisplayName.displayName(target.name())));
        create = () -> new RegistrationPopup(this, target.name(), target.apiRoot(), actions,
            ClientAccounts.store().manager::register, minecraft, current, name -> {
                if (name == null) minecraft.setScreen(owner);
                else ClientAccounts.openLogin(owner, target, name, result, true);
            });
    }

    @Override protected RegistrationPopup form() { return create.get(); }
}
