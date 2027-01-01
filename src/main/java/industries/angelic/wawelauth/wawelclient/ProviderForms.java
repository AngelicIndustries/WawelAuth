package industries.angelic.wawelauth.wawelclient;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import industries.angelic.wawelauth.client.auth.ProviderDiscovery;
import industries.angelic.wawelauth.client.auth.ProviderEditor;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.data.ProviderType;

/** Bind a review or editor to the registry and provider that opened it. */
public final class ProviderForms implements ProviderDiscovery.Service {

    private final ProviderRegistry registry;

    private final java.util.function.Supplier<ProviderRegistry> active;

    public ProviderForms(ProviderRegistry registry, java.util.function.Supplier<ProviderRegistry> active) {
        this.active = active;
        this.registry = registry;
    }

    @Override
    public CompletableFuture<ProviderDiscovery.Review> discover(String name, String url) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                ClientProvider found = registry.discoverCustomProvider(name, url);
                return new ProviderDiscovery.Review(
                    found.getName(),
                    found.getApiRoot(),
                    found.getPublicKeyFingerprint(),
                    () -> {
                        checkRegistry();
                        registry.persistProvider(found);
                    });
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        });
    }

    private void checkRegistry() {
        if (active.get() != registry) {
            throw new IllegalStateException("Provider registry changed. Reopen the account manager.");
        }
    }

    public static String address(ClientProvider provider) {
        return provider.getApiRoot() == null ? provider.getAuthServerUrl() : provider.getApiRoot();
    }

    public ProviderEditor edit(ClientProvider original) {
        return new ProviderEditor(
            original.getName(),
            original.getType() == ProviderType.CUSTOM,
            new ProviderEditor.Service() {

                @Override
                public void check(String name) {
                    checkRegistry();
                    ClientProvider current = registry.getProvider(name);
                    if (current == null || current.getType() != original.getType()
                        || current.getCreatedAt() != original.getCreatedAt()
                        || !Objects.equals(current.getApiRoot(), original.getApiRoot())
                        || !Objects.equals(current.getAuthServerUrl(), original.getAuthServerUrl())
                        || !Objects.equals(current.getSessionServerUrl(), original.getSessionServerUrl())
                        || !Objects.equals(current.getServicesUrl(), original.getServicesUrl())
                        || !Objects.equals(current.getPublicKeyFingerprint(), original.getPublicKeyFingerprint())) {
                        throw new IllegalStateException("Provider changed. Reopen provider settings.");
                    }
                }

                @Override
                public void rename(String previous, String next) {
                    check(previous);
                    registry.renameProvider(previous, next);
                }

                @Override
                public void remove(String name) {
                    check(name);
                    registry.removeProvider(name);
                }
            });
    }
}
