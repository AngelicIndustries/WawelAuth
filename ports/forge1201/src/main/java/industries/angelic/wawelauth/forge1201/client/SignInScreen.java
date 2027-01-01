package industries.angelic.wawelauth.forge1201.client;

import java.util.function.LongConsumer;
import java.util.function.Supplier;

import industries.angelic.wawelauth.client.gui.LoginPopup;
import industries.angelic.wawelauth.client.gui.ProviderDisplayName;
import industries.angelic.wawelauth.wawelclient.AccountLogins;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;

final class SignInScreen extends FormScreen {
    private final Supplier<LoginPopup> create;

    SignInScreen(Screen parent, String name, TrustedProvider target, String prefill, AccountLogins service, LongConsumer result,
                 boolean registered) {
        super(ProviderDisplayName.isOfflineProvider(name) ? I18n.get("wawelauth.gui.login.offline_title")
            : I18n.get("wawelauth.gui.login.title", ProviderDisplayName.displayName(name)));
        create = () -> new LoginPopup(this, name, target == null ? null : target.apiRoot(), prefill, registered, service, minecraft,
            () -> ProviderDisplayName.isOfflineProvider(name) || ClientAccounts.providers().stream()
                .anyMatch(provider -> provider.name().equals(name) && provider.sameEndpoints(target)), id -> {
                if (id == null) minecraft.setScreen(parent);
                else result.accept(id);
            });
    }

    @Override protected LoginPopup form() { return create.get(); }
}
