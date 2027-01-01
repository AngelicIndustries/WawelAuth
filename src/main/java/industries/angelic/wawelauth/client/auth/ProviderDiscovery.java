package industries.angelic.wawelauth.client.auth;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Discovery produces one review. Only the separate Trust action can save the provider. */
public final class ProviderDiscovery extends AccountForm<ProviderDiscovery.Review, AccountForm.View> {

    public interface Service {

        CompletableFuture<Review> discover(String name, String url);
    }

    public static final class Review {

        public final String name;
        public final String root;
        public final String fingerprint;
        private Runnable save;

        public Review(String name, String root, String fingerprint, Runnable save) {
            this.name = name;
            this.root = root;
            this.fingerprint = fingerprint;
            this.save = save;
        }

        public void reject() {
            save = null;
        }

        public void trust() {
            Runnable commit = save;
            if (commit == null) throw new IllegalStateException("Provider review has ended");
            save = null;
            commit.run();
        }
    }

    private final Service service;

    public ProviderDiscovery(Service service, Executor ui, View view, Consumer<Review> review) {
        super(null, ui, view, review);
        this.service = service;
    }

    @Override
    void discard(Object result) {
        if (result instanceof Review) ((Review) result).reject();
    }

    public void submit(String displayName, String address) {
        if (!ready()) return;
        String name = displayName.trim();
        String url = address.trim();
        if (name.isEmpty()) error("wawelauth.gui.add_provider.error.name_required");
        else if (url.isEmpty()) error("wawelauth.gui.add_provider.error.url_required");
        else start("wawelauth.gui.add_provider.status.discovering", () -> service.discover(name, url));
    }
}
