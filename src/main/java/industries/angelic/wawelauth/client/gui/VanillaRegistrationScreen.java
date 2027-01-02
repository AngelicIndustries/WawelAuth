package industries.angelic.wawelauth.client.gui;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import industries.angelic.wawelauth.client.auth.RegistrationFlow;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;

final class VanillaRegistrationScreen extends LegacyFormScreen {

    private final Supplier<RegistrationPopup> create;

    VanillaRegistrationScreen(ClientProvider provider, AccountActions actions, RegistrationFlow.Service service,
        BooleanSupplier current, Consumer<String> result) {
        create = () -> new RegistrationPopup(
            this,
            provider.getName(),
            TrustedProvider.displayRoot(provider),
            actions,
            service,
            task -> mc.func_152344_a(task),
            current,
            result);
    }

    @Override
    protected RegistrationPopup form() {
        return create.get();
    }
}
