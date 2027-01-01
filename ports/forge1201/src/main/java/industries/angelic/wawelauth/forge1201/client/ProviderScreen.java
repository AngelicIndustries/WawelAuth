package industries.angelic.wawelauth.forge1201.client;

import static net.minecraft.client.resources.language.I18n.get;

import industries.angelic.wawelauth.client.gui.AddProviderPopup;
import industries.angelic.wawelauth.client.gui.FormPopup;
import industries.angelic.wawelauth.client.gui.ProviderSettingsPopup;
import industries.angelic.wawelauth.client.gui.ProxyEditorTarget;
import industries.angelic.wawelauth.wawelclient.ProviderForms;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;

final class ProviderScreen extends FormScreen {
    private final ManagerScreen owner;
    private final ClientProvider provider;

    ProviderScreen(ManagerScreen owner, ClientProvider provider) {
        super(get(provider == null ? AddProviderPopup.TITLE : ProviderSettingsPopup.TITLE));
        this.owner = owner;
        this.provider = provider;
    }

    @Override protected FormPopup form() {
        var registry = ClientAccounts.store().registry;
        var forms = new ProviderForms(registry, () -> ClientAccounts.store().registry);
        if (provider == null) return new AddProviderPopup(this, forms, minecraft, added -> {
            if (added == null) minecraft.setScreen(owner);
            else owner.reopen(added, -1);
        });
        return new ProviderSettingsPopup(this, forms.edit(provider), ProviderForms.address(provider), (name, proxy) -> {
            if (proxy) {
                var current = registry.getProvider(name);
                owner.providerClosed(provider.getName(), name, new ProxyScreen(owner, ProxyEditorTarget.provider(registry, current)));
            } else owner.providerClosed(provider.getName(), name, owner);
        });
    }
}
