package industries.angelic.wawelauth.wawelserver;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.wawelserver.AdmissionWorkers.Result;

public class AdmissionWorkersTest {

    private final AtomicLong now = new AtomicLong();

    @Test(timeout = 5000)
    public void slowCallsStayOffTheCallerAndQueuedWorkExpiresWithoutRunning() throws Exception {
        try (AdmissionWorkers workers = new AdmissionWorkers(1, 1, now::get, 5)) {
            Thread caller = Thread.currentThread();
            CountDownLatch started = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            AdmissionWorkers.Check slow = workers.submit(() -> {
                Assert.assertNotSame(caller, Thread.currentThread());
                started.countDown();
                release.await();
                return Result.ADMITTED;
            });
            Assert.assertTrue(started.await(2, TimeUnit.SECONDS));
            Assert.assertEquals(Result.PENDING, slow.poll());
            AtomicLong ran = new AtomicLong();
            AdmissionWorkers.Check queued = workers.submit(() -> {
                ran.incrementAndGet();
                return Result.ADMITTED;
            });
            Assert.assertEquals(
                Result.REFUSED,
                workers.submit(() -> Result.ADMITTED)
                    .poll());
            now.set(5);
            release.countDown();
            Assert.assertEquals(Result.REFUSED, slow.poll());
            Assert.assertEquals(Result.REFUSED, queued.poll());
            Assert.assertEquals(0, ran.get());
        }
    }

    @Test(timeout = 5000)
    public void errorCancellationAndShutdownCannotProduceAdmission() throws Exception {
        AdmissionWorkers workers = new AdmissionWorkers(1, 3, now::get, 5);
        try {
            AdmissionWorkers.Check failed = workers.submit(() -> { throw new IOException(); });
            AdmissionWorkers.Check cancelled = workers.submit(() -> Result.ADMITTED);
            CountDownLatch finished = new CountDownLatch(1);
            AdmissionWorkers.Check last = workers.submit(() -> {
                finished.countDown();
                return Result.ADMITTED;
            });
            Assert.assertTrue(finished.await(2, TimeUnit.SECONDS));
            cancelled.cancel();
            Assert.assertEquals(Result.REFUSED, failed.poll());
            Assert.assertEquals(Result.REFUSED, cancelled.poll());
            workers.close();
            Assert.assertEquals(Result.REFUSED, last.poll());
            Assert.assertEquals(
                Result.REFUSED,
                workers.submit(() -> Result.ADMITTED)
                    .poll());
        } finally {
            workers.close();
        }
    }
}
