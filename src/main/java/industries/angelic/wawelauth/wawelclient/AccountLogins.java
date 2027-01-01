package industries.angelic.wawelauth.wawelclient;

import java.net.URI;
import java.util.EnumSet;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import industries.angelic.wawelauth.client.auth.LoginFlow;
import industries.angelic.wawelauth.client.auth.LoginStep;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.oauth.ProviderOAuthClient;
import industries.angelic.wawelauth.wawelclient.oauth.ProviderOAuthClients;

/** Keep mutable account records on the client side of the portable login API. */
public final class AccountLogins implements LoginFlow.Service {

    private final AccountManager manager;

    private final ClientProvider target;
    private final DeviceLogin device;
    private final java.util.concurrent.Executor worker;

    public AccountLogins(AccountManager manager) {
        this.manager = manager;
        target = null;
        device = null;
        worker = null;
    }

    /** Bind a form to the provider the player saw, with an optional screen-owned device grant. */
    public AccountLogins(AccountStore store, TrustedProvider provider, java.util.concurrent.Executor executor,
        Consumer<URI> browser) {
        manager = store.manager;
        target = store.registry.getProvider(provider.name());
        if (!provider.sameEndpoints(TrustedProvider.from(target)))
            throw new IllegalArgumentException("Provider changed");
        worker = executor;
        ProviderOAuthClient oauth = ProviderOAuthClients.resolve(target);
        device = oauth != null && oauth.matchesRoot(provider.apiRoot())
            ? new DeviceLogin(provider, browser, oauth.transport(target, null))
            : null;
    }

    @Override
    public DeviceLogin device() {
        return device;
    }

    @Override
    public CompletableFuture<LoginStep> beginOAuth(String provider, String hint, Consumer<String> status,
        Consumer<String> code) {
        if (target == null) return LoginFlow.Service.super.beginOAuth(provider, hint, status, code);
        if (device == null || !target.getName()
            .equals(provider)) throw new IllegalArgumentException("Provider changed");
        return device.start(code, worker)
            .thenApply(result -> {
                code.accept(null);
                return manager.verifiedDevice(target, result);
            });
    }

    @Override
    public EnumSet<LoginMethod> loginMethods(String provider) {
        return device == null ? manager.loginMethods(provider) : EnumSet.of(LoginMethod.OAUTH);
    }

    @Override
    public CompletableFuture<Long> authenticate(String provider, String username, String password) {
        return manager.authenticate(provider, username, password)
            .thenApply(ClientAccount::getId);
    }

    @Override
    public CompletableFuture<LoginStep> beginPassword(String provider, String username, String password,
        Consumer<String> progress) {
        return manager.beginPassword(provider, username, password, target);
    }

    @Override
    public CompletableFuture<Long> microsoft(String provider, Consumer<String> progress) {
        return manager.authenticateMicrosoft(provider, progress)
            .thenApply(ClientAccount::getId);
    }

    @Override
    public CompletableFuture<Long> oauth(String provider, String hint, Consumer<String> progress,
        Consumer<String> code) {
        return manager.authenticateOAuth(provider, hint, progress, code)
            .thenApply(ClientAccount::getId);
    }

    public ClientAccount resolve(String provider, long id) {
        ClientAccount account = manager.getAccount(id);
        return account != null && provider.equals(account.getProviderName()) ? account : null;
    }
}
