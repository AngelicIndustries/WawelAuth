package industries.angelic.wawelauth.wawelcore.admission;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.cert.X509Certificate;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import javax.net.ssl.SSLSocket;

/** Private proxy listener. A transfer property identifies an attempt, never its destination or owner. */
public final class AdmissionServer implements AutoCloseable {

    /** Called concurrently on workers. Throw on refusal. Commit must be durable before returning. */
    public interface Authority {

        boolean existingOwner(UUID attempt, String backend, UUID player, String name) throws IOException;

        void commit(UUID attempt, String backend, UUID player, String name, boolean assignedNames) throws IOException;
    }

    private static final class Peer {

        final String name;
        final InetAddress address;

        Peer(String name, InetAddress address) {
            this.name = name;
            this.address = address;
        }
    }

    private final Map<X509Certificate, Peer> peers = new HashMap<>();
    private final Map<String, InetAddress> addresses = new HashMap<>();
    private final AdmissionTls tls;
    private final Authority authority;
    private final Consumer<Exception> failure;
    private final ServerSocket listener;
    private final Set<Socket> active = ConcurrentHashMap.newKeySet();
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(
        0,
        8,
        30,
        TimeUnit.SECONDS,
        new SynchronousQueue<>(),
        task -> daemon(task, "WA proxy admission"));

    public AdmissionServer(Path directory, String bind, Authority authority, Consumer<Exception> failure)
        throws GeneralSecurityException, IOException {
        this.authority = Objects.requireNonNull(authority);
        this.failure = Objects.requireNonNull(failure);
        tls = new AdmissionTls(directory, true);
        InetAddress address = AdmissionLink.address(bind);
        for (String line : Files.readAllLines(directory.resolve("peers"))) {
            String[] fields = line.trim()
                .split("\\s+");
            if (fields.length != 3 || !fields[0].matches("[a-zA-Z0-9_-]+")
                || !fields[2].matches("[a-zA-Z0-9_-]+[.]der"))
                throw new IOException("Expected backend ID, address and certificate filename in peers");
            Peer peer = new Peer(fields[0], new AdmissionLink(fields[1], bind).listener);
            InetAddress previous = addresses.putIfAbsent(peer.name, peer.address);
            if (previous != null && !peer.address.equals(previous))
                throw new IOException("Conflicting backend address");
            if (peers.put(tls.leaf(directory.resolve(fields[2]), false), peer) != null)
                throw new IOException("Duplicate backend certificate");
        }
        if (peers.isEmpty()) throw new IOException("Missing admission peers");
        listener = new ServerSocket(tls.port, 8, address);
        daemon(this::accept, "WA admission listener").start();
    }

    /** Match proxy configuration to the same numeric private address used for reverse admission. */
    public boolean acceptsDestination(String name, String host) {
        InetAddress expected = addresses.get(name);
        return expected != null && expected.equals(AdmissionLink.address(host));
    }

    private static Thread daemon(Runnable task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        return thread;
    }

    private void accept() {
        while (!listener.isClosed()) {
            try {
                Socket socket = listener.accept();
                active.add(socket);
                try {
                    workers.execute(() -> serve(socket));
                } catch (RejectedExecutionException full) {
                    release(socket);
                    if (!listener.isClosed()) failure.accept(full);
                }
            } catch (IOException stopped) {
                if (!listener.isClosed()) failure.accept(stopped);
                close();
            }
        }
    }

    private void serve(Socket socket) {
        try {
            socket.setSoTimeout(2000);
            try (SSLSocket ssl = (SSLSocket) tls.context.getSocketFactory()
                .createSocket(
                    socket,
                    socket.getInetAddress()
                        .getHostAddress(),
                    socket.getPort(),
                    true)) {
                ssl.setUseClientMode(false);
                ssl.setNeedClientAuth(true);
                ssl.setEnabledProtocols(AdmissionTls.protocols(ssl.getEnabledProtocols()));
                ssl.startHandshake();
                X509Certificate leaf = (X509Certificate) ssl.getSession()
                    .getPeerCertificates()[0];
                tls.checkValidity(leaf);
                Peer peer = peers.get(leaf);
                if (peer == null || !peer.address.equals(socket.getInetAddress()))
                    throw new IOException("Unrecognized admission peer");
                int reply = AdmissionWire.handle(new DataInputStream(ssl.getInputStream()), peer.name, authority);
                ssl.getOutputStream()
                    .write(reply);
                ssl.getOutputStream()
                    .flush();
            }
        } catch (IOException | GeneralSecurityException | RuntimeException refused) {
            if (!listener.isClosed()) failure.accept(refused);
        } finally {
            release(socket);
        }
    }

    private void release(Socket socket) {
        active.remove(socket);
        try {
            socket.close();
        } catch (IOException ignored) {}
    }

    @Override
    public void close() {
        try {
            listener.close();
        } catch (IOException ignored) {}
        workers.shutdownNow();
        active.forEach(this::release);
    }
}
