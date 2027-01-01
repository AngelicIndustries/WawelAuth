package industries.angelic.wawelauth.client.auth;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** Password changes keep the form open. Only a successful deletion returns to the manager. */
public final class CredentialFlow extends AccountForm<Void, AccountForm.View> {

    public interface Change {

        CompletableFuture<Void> submit(String current, String next, String proof);
    }

    public interface Delete {

        CompletableFuture<Void> submit(String current, String proof);
    }

    private static final String KEY = "wawelauth.gui.credentials.";
    private final Change change;
    private final Delete delete;

    public CredentialFlow(String provider, Executor ui, View view, Change change, Delete delete, Runnable deleted) {
        super(provider, ui, view, ignored -> deleted.run());
        this.change = change;
        this.delete = delete;
    }

    public boolean busy() {
        return currentRequest() != null;
    }

    public void change(String password, String next, String proof) {
        if (!ready()) return;
        start(
            KEY + "status.updating",
            () -> change.submit(password, next, proof),
            ignored -> prompt(null, view -> view.message(KEY + "status.changed", Tone.SUCCESS)));
    }

    public void delete(String password, String proof) {
        if (ready()) start(KEY + "status.deleting", () -> delete.submit(password, proof));
    }
}
