package industries.angelic.wawelauth.client.gui;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import industries.angelic.wawelauth.client.auth.LoginFlow;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;

final class VanillaLoginScreen extends LegacyFormScreen {

    private final Supplier<LoginPopup> create;

    VanillaLoginScreen(ClientProvider provider, String registered, LoginFlow.Service service, BooleanSupplier current,
        Consumer<Long> result) {
        this(provider, registered, registered != null, service, current, result);
    }

    static VanillaLoginScreen prefilled(ClientProvider provider, String username, LoginFlow.Service service,
        BooleanSupplier current, Consumer<Long> result) {
        return new VanillaLoginScreen(provider, username, false, service, current, result);
    }

    private VanillaLoginScreen(ClientProvider provider, String initial, boolean registered, LoginFlow.Service service,
        BooleanSupplier current, Consumer<Long> result) {
        create = () -> new LoginPopup(
            this,
            provider.getName(),
            TrustedProvider.displayRoot(provider),
            initial,
            registered,
            service,
            task -> mc.func_152344_a(task),
            current,
            result);
    }

    @Override
    protected LoginPopup form() {
        return create.get();
    }
}
