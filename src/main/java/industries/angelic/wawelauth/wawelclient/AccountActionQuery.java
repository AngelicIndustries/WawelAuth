package industries.angelic.wawelauth.wawelclient;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;

/** One selection's lookup. Replacing the future makes late results harmless, even on a same-name edit. */
public final class AccountActionQuery {

    private String name;
    private String root;
    private String services;
    private String auth;
    private String fingerprint;
    private CompletableFuture<AccountActions> request;

    public void invalidate() {
        request = null;
    }

    public void update(ClientProvider provider, Function<String, CompletableFuture<AccountActions>> probe) {
        AccountActions local = AccountActionPolicy.beforeProbe(provider);
        if (local.status() != AccountActions.Status.PENDING) {
            invalidate();
        } else if (!matches(provider)) {
            name = provider.getName();
            root = provider.getApiRoot();
            services = provider.getServicesUrl();
            auth = provider.getAuthServerUrl();
            fingerprint = provider.getPublicKeyFingerprint();
            request = probe.apply(name);
        }
    }

    public AccountActions current(ClientProvider provider) {
        if (!matches(provider)) return AccountActionPolicy.beforeProbe(provider);
        return request.getNow(AccountActions.PENDING);
    }

    private boolean matches(ClientProvider provider) {
        return request != null && provider != null
            && Objects.equals(name, provider.getName())
            && Objects.equals(root, provider.getApiRoot())
            && Objects.equals(services, provider.getServicesUrl())
            && Objects.equals(auth, provider.getAuthServerUrl())
            && Objects.equals(fingerprint, provider.getPublicKeyFingerprint());
    }
}
