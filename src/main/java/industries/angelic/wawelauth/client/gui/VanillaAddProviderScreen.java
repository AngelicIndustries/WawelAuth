package industries.angelic.wawelauth.client.gui;

import java.util.function.Consumer;

import industries.angelic.wawelauth.client.auth.ProviderDiscovery;

final class VanillaAddProviderScreen extends LegacyFormScreen {

    private final ProviderDiscovery.Service service;
    private final Consumer<String> result;

    VanillaAddProviderScreen(ProviderDiscovery.Service service, Consumer<String> result) {
        this.service = service;
        this.result = result;
    }

    @Override
    protected AddProviderPopup form() {
        return new AddProviderPopup(this, service, task -> mc.func_152344_a(task), result);
    }
}
