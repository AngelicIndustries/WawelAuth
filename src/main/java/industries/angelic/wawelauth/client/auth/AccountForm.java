package industries.angelic.wawelauth.client.auth;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** One opening on the UI thread. Only the view retains transient provider messages and device prompts. */
public abstract class AccountForm<T> {

    public enum Tone {
        PROGRESS,
        ERROR,
        SUCCESS
    }

    public interface View {

        void message(String key, Tone tone);

        void text(String text, Tone tone);

        void deviceCode(String code);
    }

    final String provider;
    private final Executor ui;
    private View view;
    private Consumer<T> success;
    private Object attempt;

    AccountForm(String provider, Executor ui, View view, Consumer<T> success) {
        this.provider = provider == null ? "" : provider;
        this.ui = ui;
        this.view = view;
        this.success = success;
    }

    public final boolean ready() {
        return view != null && attempt == null;
    }

    /** Detach even when the underlying service cannot stop its work. */
    public final void close() {
        if (view == null) return;
        attempt = null;
        view.deviceCode(null);
        view.text("", Tone.PROGRESS);
        view = null;
        success = null;
    }

    final void error(String key) {
        view.message(key, Tone.ERROR);
    }

    final void start(String key, Supplier<CompletableFuture<T>> submit) {
        Object request = new Object();
        attempt = request;
        view.message(key, Tone.PROGRESS);
        CompletableFuture<T> future;
        try {
            future = submit.get();
        } catch (RuntimeException failure) {
            finish(request, null, failure);
            return;
        }
        future.whenComplete((result, failure) -> ui.execute(() -> finish(request, result, failure)));
    }

    // Capture the attempt before handing a callback to a worker. Only inspect mutable state on the UI thread.
    final Consumer<String> updates(BiConsumer<View, String> update) {
        Object request = attempt;
        return value -> ui.execute(() -> { if (attempt == request) update.accept(view, value); });
    }

    private void finish(Object request, T result, Throwable failure) {
        if (attempt != request) return;
        if (failure != null) {
            attempt = null;
            view.deviceCode(null);
            Throwable cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause()
                : failure;
            String message = cause.getMessage();
            view.text(
                message == null ? cause.getClass()
                    .getSimpleName() : message,
                Tone.ERROR);
            return;
        }
        Consumer<T> complete = success;
        close();
        complete.accept(result);
    }
}
