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
        boolean admitted;
        boolean supportsAssignedNames;
        Transfer transfer;

        void admit() {
            if (!admitted) {
                reservation.admit();
                admitted = true;
            }
        }

        Player(Reservation reservation, String sessionUrl) {
            this.reservation = reservation;
            this.sessionUrl = sessionUrl;
        }
    }

    private static final class Transfer {

        final UUID attempt = UUID.randomUUID();
        final String destination;
        boolean inspected;
        boolean approved;
        boolean supportsAssignedNames;

        Transfer(String destination) {
            this.destination = Objects.requireNonNull(destination);
        }
    }

    private final ServerNames names;
    private final boolean requireAdmission;
    private final Map<UUID, Player> attempts = new LinkedHashMap<>();
    private final Map<C, Player> connections = new IdentityHashMap<>();

    public ProxyRoster(ServerNames names) {
        this(names, false);
    }

    /** Require the destination to confirm each transfer before reporting it as connected. */
    public static <C> ProxyRoster<C> guarded(ServerNames names) {
        return new ProxyRoster<>(names, true);
    }

    private ProxyRoster(ServerNames names, boolean requireAdmission) {
        this.names = Objects.requireNonNull(names);
        this.requireAdmission = requireAdmission;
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

    /** Modern Velocity negotiates support on the client connection before any backend is selected. */
    public synchronized void assignedNamesSupported(C connection) {
        player(connection).supportsAssignedNames = true;
    }

    /** The legacy forwarding control has no separate backend callback. */
    public synchronized Entry connected(C connection, String backend) {
        if (requireAdmission) throw new IllegalStateException("Backend admission required");
        Objects.requireNonNull(backend);
        Player player = player(connection);
        player.admit();
        player.backend = backend;
        return player.reservation.entry;
    }

    /** One outstanding destination per connection. A retry supersedes the previous attempt. */
    public synchronized UUID begin(C connection, String destination) {
        if (!requireAdmission) throw new IllegalStateException("Backend admission disabled");
        Player player = player(connection);
        Transfer transfer = new Transfer(destination);
        clearTransfer(player);
        player.transfer = transfer;
        attempts.put(transfer.attempt, player);
        return transfer.attempt;
    }

    /** Before Forge asks for the dimension, verify the destination and distinguish existing saves from new players. */
    public synchronized boolean inspect(UUID attempt, String authenticatedBackend, UUID id, String name) {
        Player player = transfer(attempt, authenticatedBackend, id, name);
        if (player.transfer.inspected) throw new IllegalStateException("Duplicate backend inspection");
        player.transfer.inspected = true;
        return names.find(id) != null;
    }

    private Player transfer(UUID attempt, String authenticatedBackend, UUID id, String name) {
        Player player = attempts.get(attempt);
        if (player == null || !player.transfer.destination.equals(authenticatedBackend))
            throw new IllegalStateException("Unknown backend transfer");
        Entry entry = player.reservation.entry;
        if (player.transfer.approved || !entry.id.equals(id) || !entry.name.equals(name))
            throw new IllegalStateException("Unexpected backend profile");
        return player;
    }

    /**
     * The caller must authenticate the backend independently. The attempt ID is only a correlation value.
     * Confirm durable ownership before acknowledging. Keep the previous roster until the actual switch.
     */
    public synchronized Entry admit(UUID attempt, String authenticatedBackend, UUID id, String name,
        boolean supportsAssignedNames) {
        Player player = transfer(attempt, authenticatedBackend, id, name);
        if (!player.transfer.inspected) throw new IllegalStateException("Missing backend inspection");
        Entry entry = player.reservation.entry;
        // Velocity may relay the initial FML REGISTER only to the first backend. Carry evidence
        // from a completed join on this client connection, never from an earlier login of the same UUID.
        boolean capable = supportsAssignedNames || player.supportsAssignedNames;
        if (!capable && !entry.original.equals(entry.name))
            throw new IllegalStateException("Client needs assigned name support");
        player.admit();
        player.transfer.supportsAssignedNames = capable;
        player.transfer.approved = true;
        return entry;
    }

    public synchronized Entry connected(C connection, String destination, UUID attempt) {
        Player player = player(connection);
        Transfer transfer = player.transfer;
        if (transfer == null || !transfer.approved
            || !transfer.attempt.equals(attempt)
            || !transfer.destination.equals(destination))
            throw new IllegalStateException("Unconfirmed backend transfer");
        player.supportsAssignedNames = transfer.supportsAssignedNames;
        clearTransfer(player);
        player.backend = destination;
        return player.reservation.entry;
    }

    public synchronized void cancel(C connection, UUID attempt) {
        Player player = connections.get(connection);
        if (player != null && player.transfer != null && player.transfer.attempt.equals(attempt)) clearTransfer(player);
    }

    private void clearTransfer(Player player) {
        if (player.transfer != null) attempts.remove(player.transfer.attempt);
        player.transfer = null;
    }

    private Player player(C connection) {
        Player player = connections.get(connection);
        if (player == null) throw new IllegalStateException("Connection has no reservation");
        return player;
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
        if (player != null) {
            clearTransfer(player);
            player.reservation.close();
        }
    }
}
