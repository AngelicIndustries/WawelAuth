package industries.angelic.wawelauth.wawelserver;

import java.io.IOException;
import java.net.SocketAddress;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import industries.angelic.wawelauth.wawelcore.admission.AdmissionClient;
import industries.angelic.wawelauth.wawelcore.admission.AdmissionLink;
import industries.angelic.wawelauth.wawelserver.AdmissionWorkers.Result;

/** One private backend. The game adapter decides when inspection and confirmation may run. */
public final class BackendAdmission implements AutoCloseable {

    private final AdmissionClient authority;
    private final AdmissionLink network;
    private final AdmissionWorkers workers = new AdmissionWorkers(2, 32, System::nanoTime, TimeUnit.SECONDS.toNanos(5));

    public BackendAdmission(Path directory, String bind, String proxy) {
        network = new AdmissionLink(bind, proxy);
        try {
            authority = new AdmissionClient(directory, network);
        } catch (IOException | GeneralSecurityException failure) {
            throw new IllegalStateException("Cannot configure proxy admission", failure);
        }
    }

    public boolean accepts(SocketAddress local, SocketAddress remote) {
        return network.accepts(local, remote);
    }

    public AdmissionWorkers.Check inspect(UUID attempt, UUID id, String name) {
        return workers.submit(() -> authority.existingOwner(attempt, id, name) ? Result.RETURNING : Result.NEW);
    }

    public AdmissionWorkers.Check confirm(UUID attempt, UUID id, String name, boolean capable) {
        return workers.submit(() -> authority.confirm(attempt, id, name, capable) ? Result.ADMITTED : Result.REFUSED);
    }

    @Override
    public void close() {
        workers.close();
    }

    public static boolean configured(String enabled, String directory, String proxy) {
        if ("true".equalsIgnoreCase(enabled)) {
            if (directory == null || directory.trim()
                .isEmpty()) throw new IllegalStateException("Missing wawelauth.proxyAdmission directory");
            return true;
        }
        if ((enabled != null && !"false".equalsIgnoreCase(enabled)) || directory != null || proxy != null)
            throw new IllegalStateException("Incomplete proxy backend settings. Check wawelauth.proxyBackend");
        return false;
    }
}
