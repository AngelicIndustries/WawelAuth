package industries.angelic.wawelauth.wawelserver;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/** Only immutable transfer data crosses to the worker. The game thread polls without waiting. */
public final class AdmissionWorkers implements AutoCloseable {

    public enum Result {
        PENDING,
        REFUSED,
        NEW,
        RETURNING,
        ADMITTED
    }

    private final ThreadPoolExecutor pool;
    private final LongSupplier clock;
    private final long timeout;

    AdmissionWorkers(int parallelism, int capacity, LongSupplier clock, long timeout) {
        this.clock = clock;
        this.timeout = timeout;
        pool = new ThreadPoolExecutor(
            parallelism,
            parallelism,
            0,
            TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(capacity),
            task -> {
                Thread worker = new Thread(task, "WA backend admission");
                worker.setDaemon(true);
                return worker;
            });
    }

    public final class Check {

        private final long started = clock.getAsLong();
        private Future<Result> future;
        private volatile boolean cancelled;

        Check(Callable<Result> operation) {
            try {
                future = pool.submit(() -> expired() ? Result.REFUSED : operation.call());
            } catch (RejectedExecutionException full) {
                // Overload never falls back to running the operation on the caller.
            }
        }

        private boolean expired() {
            return clock.getAsLong() - started >= timeout;
        }

        public Result poll() {
            if (cancelled || future == null) return Result.REFUSED;
            if (expired() || pool.isShutdown()) {
                cancel();
                return Result.REFUSED;
            }
            if (!future.isDone()) return Result.PENDING;
            try {
                return future.get();
            } catch (InterruptedException interrupted) {
                Thread.currentThread()
                    .interrupt();
            } catch (ExecutionException | CancellationException failed) {
                // Transport errors and cancelled calls never grant permission.
            }
            return Result.REFUSED;
        }

        public void cancel() {
            cancelled = true;
            if (future != null) future.cancel(true);
        }
    }

    Check submit(Callable<Result> operation) {
        return new Check(operation);
    }

    @Override
    public void close() {
        pool.shutdownNow();
    }
}
