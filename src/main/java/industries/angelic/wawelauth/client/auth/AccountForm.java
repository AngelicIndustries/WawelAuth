package industries.angelic.wawelauth.client.auth;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** One opening on the UI thread. Only the view retains transient provider messages and device prompts. */
public abstract class AccountForm<T, V extends AccountForm.View> {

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
    private V view;
    private Consumer<T> success;
    private Object attempt;

    AccountForm(String provider, Executor ui, V view, Consumer<T> success) {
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
        View previous = view;
        discard(attempt);
        attempt = null;
        view = null;
        success = null;
        previous.deviceCode(null);
        previous.text("", Tone.PROGRESS);
    }

    void discard(Object request) {}

    final void error(String key) {
        view.message(key, Tone.ERROR);
    }

    final void start(String key, Supplier<CompletableFuture<T>> submit) {
        start(key, submit, this::succeed);
    }

    /** Each stage replaces the previous one, including its queued progress callbacks. */
    final <R> void start(String key, Supplier<CompletableFuture<R>> submit, Consumer<R> next) {
        Object request = new Object();
        attempt = request;
        view.message(key, Tone.PROGRESS);
        if (attempt != request) return;
        CompletableFuture<R> future;
        try {
            future = submit.get();
        } catch (RuntimeException failure) {
            fail(request, failure);
            return;
        }
        future.whenComplete((result, failure) -> ui.execute(() -> {
            if (attempt != request) {
                discard(result);
                return;
            }
            if (failure != null) fail(request, failure);
            else next.accept(result);
        }));
    }

    final void prompt(Object request, Consumer<V> show) {
        attempt = request;
        show.accept(view);
    }

    final Object currentRequest() {
        return attempt;
    }

    // Capture the attempt before handing a callback to a worker. Only inspect mutable state on the UI thread.
    final Consumer<String> updates(BiConsumer<V, String> update) {
        Object request = attempt;
        return value -> ui.execute(() -> { if (attempt == request) update.accept(view, value); });
    }

    private void fail(Object request, Throwable failure) {
        if (attempt != request) return;
        attempt = null;
        view.deviceCode(null);
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause()
            : failure;
        String message = cause.getMessage();
        view.text(
            message == null ? cause.getClass()
                .getSimpleName() : message,
            Tone.ERROR);
    }

    private void succeed(T result) {
        Consumer<T> complete = success;
        close();
        complete.accept(result);
    }
}
