import java.io.IOException;
import java.net.SocketTimeoutException;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import industries.angelic.wawelauth.wawelcore.admission.AdmissionClient;
import industries.angelic.wawelauth.wawelcore.admission.AdmissionLink;
import industries.angelic.wawelauth.wawelcore.admission.AdmissionServer;

/** Synthetic identities only. The Python runner prepares throwaway bundles. */
public final class AdmissionCheck implements AdmissionServer.Authority {
    private final UUID attempt = UUID.randomUUID();
    private final UUID player = UUID.randomUUID();
    private final AtomicInteger calls = new AtomicInteger();
    private final CountDownLatch started = new CountDownLatch(1);
    private final CountDownLatch resume = new CountDownLatch(1);

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    @Override
    public boolean existingOwner(UUID transfer, String backend, UUID id, String name) {
        calls.incrementAndGet();
        check(transfer.equals(attempt) && id.equals(player) && name.equals("Jack_2"));
        check(backend.equals("first") || backend.equals("second"));
        return backend.equals("first");
    }

    @Override
    public void commit(UUID transfer, String backend, UUID id, String name, boolean assigned) throws IOException {
        check(name.equals("Timeout") || (existingOwner(transfer, backend, id, name) && assigned));
        started.countDown();
        try {
            if (name.equals("Timeout")) {
                new CountDownLatch(1).await(6, TimeUnit.SECONDS);
                throw new IOException("Did not receive shutdown");
            }
            if (!resume.await(4, TimeUnit.SECONDS)) throw new IOException("Wait expired");
        } catch (InterruptedException stopped) {
            throw new IOException(stopped);
        }
    }

    private AdmissionServer listen(String folder) throws Exception {
        return new AdmissionServer(Paths.get(folder), "127.0.0.1", this, failure -> {});
    }

    private static AdmissionClient client(String folder, String local) throws Exception {
        return new AdmissionClient(Paths.get(folder), new AdmissionLink(local, "127.0.0.1"));
    }

    private boolean inspect(AdmissionClient client) throws IOException {
        return client.existingOwner(attempt, player, "Jack_2");
    }

    private void denied(AdmissionClient client) {
        int before = calls.get();
        try {
            inspect(client);
            throw new AssertionError("Expected refusal");
        } catch (IOException expected) {
            check(calls.get() == before);
        }
    }

    private void run() throws Exception {
        String first = "127.0.0.2";
        String second = "127.0.0.3";
        for (String bad : new String[]{"ambiguous", "conflict", "missing"}) {
            try (AdmissionServer ignored = listen(bad)) {
                throw new AssertionError(bad);
            } catch (IOException expected) {}
        }
        for (String bad : new String[]{"mismatch", "old/proxy"}) {
            try {
                client(bad, first);
                throw new AssertionError(bad);
            } catch (GeneralSecurityException expected) {}
        }
        AdmissionClient old = client("old/first", first);
        AdmissionClient next = client("new/first", first);
        AdmissionClient other = client("old/second", second);
        try (AdmissionServer ignored = listen("old/proxy")) {
            check(inspect(old));
            check(!inspect(other));
            denied(next);
            denied(client("old/first", second));
            denied(client("other/first", first));
            FutureTask<Boolean> commit = new FutureTask<>(() -> old.confirm(attempt, player, "Jack_2", true));
            new Thread(commit).start();
            try {
                check(started.await(3, TimeUnit.SECONDS));
                check(!inspect(other));
            } finally {
                resume.countDown();
            }
            check(commit.get(3, TimeUnit.SECONDS));
            try {
                old.confirm(attempt, player, "Timeout", false);
                throw new AssertionError("Expected a read timeout");
            } catch (SocketTimeoutException expected) {
                check(!inspect(other));
            }
        }
        denied(old);
        try (AdmissionServer ignored = listen("overlap")) {
            check(inspect(old) && inspect(next));
        }
        try (AdmissionServer ignored = listen("new/proxy")) {
            denied(old);
            check(inspect(next));
        }
        try (AdmissionServer ignored = listen("wrong-san/proxy")) {
            denied(client("wrong-san/first", first));
        }
        System.out.println("Admission passed on " + System.getProperty("java.version"));
    }

    public static void main(String[] args) throws Exception {
        new AdmissionCheck().run();
    }
}
