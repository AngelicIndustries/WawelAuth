package industries.angelic.wawelauth.client.auth;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** A provider can ask for more input or offer a verified result for the active form to save. */
public final class LoginStep {

    public interface Reply {

        CompletableFuture<LoginStep> answer(String input, Consumer<String> progress);
    }

    final Runnable cancel;
    final String message;
    final Reply reply;
    final Supplier<CompletableFuture<Long>> save;

    private LoginStep(String message, Reply reply, Supplier<CompletableFuture<Long>> save, Runnable cancel) {
        this.cancel = cancel;
        this.message = message;
        this.reply = reply;
        this.save = save;
    }

    public static LoginStep prompt(String message, Reply reply) {
        return prompt(message, reply, () -> {});
    }

    public static LoginStep prompt(String message, Reply reply, Runnable cancel) {
        return new LoginStep(
            Objects.requireNonNull(message),
            Objects.requireNonNull(reply),
            null,
            Objects.requireNonNull(cancel));
    }

    public static LoginStep ready(Supplier<CompletableFuture<Long>> save) {
        return new LoginStep(null, null, Objects.requireNonNull(save), () -> {});
    }
}
