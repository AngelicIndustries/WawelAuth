package industries.angelic.wawelauth.wawelcore.identity;

import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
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

    /** Snapshot for one viewer. Unknown connections and pending logins see no players. */
    public synchronized Map<UUID, String> providersFor(C viewer) {
        Map<UUID, String> providers = new LinkedHashMap<>();
        Player recipient = connections.get(viewer);
        if (recipient == null || recipient.backend == null) return providers;
        for (Player player : connections.values()) {
            if (recipient.backend.equals(player.backend) && player.sessionUrl != null) {
                providers.put(player.reservation.entry.id, player.sessionUrl);
            }
        }
        return providers;
    }

    /** Cancellations and final client disconnects both release exactly this reservation. */
    public synchronized void disconnect(C connection) {
        Player player = connections.remove(connection);
        if (player != null) player.reservation.close();
    }
}
