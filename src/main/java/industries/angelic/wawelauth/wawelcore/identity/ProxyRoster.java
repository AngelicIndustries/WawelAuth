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

    /** Apply the returned name before forwarding the profile. No assignment is saved until admission. */
    public synchronized Entry reserve(C connection, UUID id, String issuer, String original, String sessionUrl) {
        Objects.requireNonNull(connection);
        if (connections.containsKey(connection)) throw new IllegalStateException("Connection already reserved");
        Reservation reservation = names.reserve(id, issuer, original);
        connections.put(connection, new Player(reservation, sessionUrl));
        return reservation.entry;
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
