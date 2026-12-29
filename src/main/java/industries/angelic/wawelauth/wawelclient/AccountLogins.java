package industries.angelic.wawelauth.wawelclient;

import java.util.EnumSet;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import industries.angelic.wawelauth.client.auth.LoginFlow;
import industries.angelic.wawelauth.client.auth.LoginStep;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;

/** Keep mutable account records on the client side of the portable login API. */
public final class AccountLogins implements LoginFlow.Service {

    private final AccountManager manager;

    public AccountLogins(AccountManager manager) {
        this.manager = manager;
    }

    @Override
    public EnumSet<LoginMethod> loginMethods(String provider) {
        return manager.loginMethods(provider);
    }

    @Override
    public CompletableFuture<Long> authenticate(String provider, String username, String password) {
        return manager.authenticate(provider, username, password)
            .thenApply(ClientAccount::getId);
    }

    @Override
    public CompletableFuture<LoginStep> beginPassword(String provider, String username, String password,
        Consumer<String> progress) {
        return manager.beginPassword(provider, username, password);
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
