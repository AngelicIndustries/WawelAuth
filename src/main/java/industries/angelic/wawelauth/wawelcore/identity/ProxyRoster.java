package industries.angelic.wawelauth.wawelcore.identity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import industries.angelic.wawelauth.wawelcore.identity.ServerNames.Entry;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames.Reservation;

/**
 * One per proxy. The adapter supplies an already verified identity and a stable object for the client connection.
 * A backend transfer changes visibility but never ends the client's reservation.
 */
public final class ProxyRoster<C> {

    private static final class Player {

        final Reservation reservation;
        final String sessionUrl;
        String backend;

        Player(Reservation reservation, String sessionUrl) {
            this.reservation = reservation;
            this.sessionUrl = sessionUrl;
        }
    }

    private final ServerNames names;
    private final Map<C, Player> connections = new IdentityHashMap<>();

    public ProxyRoster(ServerNames names) {
        this.names = Objects.requireNonNull(names);
    }

    /** A proxy may need the assigned name before it constructs the client connection object. */
    public final class Pending implements AutoCloseable {

        private final Player player;
        private boolean finished;

        private Pending(Player player) {
            this.player = player;
        }

        public Entry entry() {
            return player.reservation.entry;
        }

        /** Transfer ownership once. A different profile or a reused connection cancels this attempt. */
        public void attach(C connection, UUID id, String name) {
            synchronized (ProxyRoster.this) {
                if (finished) throw new IllegalStateException("Reservation already handed off or cancelled");
                try {
                    Objects.requireNonNull(connection);
                    if (connections.containsKey(connection))
                        throw new IllegalStateException("Connection already reserved");
                    if (!entry().id.equals(id) || !entry().name.equals(name))
                        throw new IllegalStateException("Unexpected proxy profile");
                    connections.put(connection, player);
                    finished = true;
                } finally {
                    close();
                }
            }
        }

        /** Cancel before attachment. Afterwards the connection owns the reservation. */
        @Override
        public void close() {
            synchronized (ProxyRoster.this) {
                if (finished) return;
                finished = true;
                player.reservation.close();
            }
        }
    }

    /** Apply the assigned name before forwarding. Close the handle if the login stops before attachment. */
    public Pending prepare(UUID id, String issuer, String original, String sessionUrl) {
        return new Pending(new Player(names.reserve(id, issuer, original), sessionUrl));
    }

    /** Convenience for hosts that already have a stable connection object at profile selection. */
    public Entry reserve(C connection, UUID id, String issuer, String original, String sessionUrl) {
        Pending pending = prepare(id, issuer, original, sessionUrl);
        pending.attach(connection, id, pending.entry().name);
        return pending.entry();
    }

    /** Call only on a successful backend connection. Failed transfers leave the previous backend in place. */
    public synchronized Entry connected(C connection, String backend) {
        Objects.requireNonNull(backend);
        Player player = connections.get(connection);
        if (player == null) throw new IllegalStateException("Connection has no reservation");
        if (player.backend == null) player.reservation.admit();
        player.backend = backend;
        return player.reservation.entry;
    }

    public synchronized String backendOf(C connection) {
        Player player = connections.get(connection);
        return player == null ? null : player.backend;
    }

    /** Capture the recipients and their visible providers together, before sending either packet. */
    public static final class Snapshot<C> {

        public final List<C> viewers;
        public final Map<UUID, String> providers;

        private Snapshot(List<C> viewers, Map<UUID, String> providers) {
            this.viewers = Collections.unmodifiableList(viewers);
            this.providers = Collections.unmodifiableMap(providers);
        }
    }

    public synchronized Snapshot<C> snapshot(String backend) {
        Objects.requireNonNull(backend);
        List<C> viewers = new ArrayList<>();
        Map<UUID, String> providers = new LinkedHashMap<>();
        connections.forEach((connection, player) -> {
            if (!backend.equals(player.backend)) return;
            viewers.add(connection);
            if (player.sessionUrl != null) providers.put(player.reservation.entry.id, player.sessionUrl);
        });
        return new Snapshot<>(viewers, providers);
    }

    /** Unknown connections and pending logins see no players. */
    public synchronized Map<UUID, String> providersFor(C viewer) {
        String backend = backendOf(viewer);
        return backend == null ? Collections.emptyMap() : snapshot(backend).providers;
    }

    /** Cancellations and final client disconnects both release exactly this reservation. */
    public synchronized void disconnect(C connection) {
        Player player = connections.remove(connection);
        if (player != null) player.reservation.close();
    }
}
