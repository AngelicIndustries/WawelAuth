package industries.angelic.wawelauth.wawelcore.session;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;

import industries.angelic.wawelauth.wawelcore.identity.ProxyRoster;
import industries.angelic.wawelauth.wawelcore.session.SessionVerifier.Verified;

/** Match a successful hasJoined lookup to the proxy's login event by its exact, per-connection server ID. */
public final class ProxyLogins<C> implements AutoCloseable {

    private final class Attempt {

        final Verified verified;
        final ProxyRoster<C>.Pending reservation;
        final long created;
        UUID reference;

        Attempt(Verified verified, long created) {
            this.verified = verified;
            this.created = created;
            reservation = roster
                .prepare(verified.profile.id, verified.issuer, verified.profile.name, verified.sessionUrl);
        }
    }

    private final ProxyRoster<C> roster;
    private final LongSupplier nanoTime;
    private final long ttlNanos;
    private final Map<String, Attempt> pending = new LinkedHashMap<>();
    private final Map<UUID, String> references = new LinkedHashMap<>();
    private boolean closed;

    public ProxyLogins(ProxyRoster<C> roster, LongSupplier nanoTime, long ttlNanos) {
        this.roster = Objects.requireNonNull(roster);
        this.nanoTime = Objects.requireNonNull(nanoTime);
        if (ttlNanos <= 0) throw new IllegalArgumentException("Login lifetime must be positive");
        this.ttlNanos = ttlNanos;
    }

    /** Return the assigned name for the profile response before the proxy creates a player. */
    public synchronized String prepare(Verified verified) {
        if (closed) throw new IllegalStateException("Proxy logins closed");
        if (verified == null) throw new IllegalStateException("Missing verified login");
        String serverId = verified.serverId;
        long now = nanoTime.getAsLong();
        expire(now);
        if (pending.containsKey(serverId)) throw new IllegalStateException("Duplicate proxy login");
        Attempt attempt = new Attempt(verified, now);
        pending.put(serverId, attempt);
        return attempt.reservation.entry().name;
    }

    /** For hosts that expose only the trusted session response at login. Strip the reference before forwarding. */
    public static final class ReferencedProfile {

        public final String name;
        public final UUID reference;

        private ReferencedProfile(String name, UUID reference) {
            this.name = name;
            this.reference = reference;
        }
    }

    public synchronized ReferencedProfile prepareReferenced(Verified verified) {
        String name = prepare(verified);
        UUID reference = UUID.randomUUID();
        pending.get(verified.serverId).reference = reference;
        references.put(reference, verified.serverId);
        return new ReferencedProfile(name, reference);
    }

    public synchronized Verified attachReferenced(UUID reference, C player, UUID id, String assignedName) {
        String serverId = references.get(reference);
        if (serverId == null) throw new IllegalStateException("Unknown login reference");
        return consume(serverId, reference, player, id, assignedName);
    }

    /** Consume once. Pending.attach checks both profile fields and releases the reservation on mismatch. */
    public synchronized Verified attach(String serverId, C player, UUID id, String assignedName) {
        return consume(serverId, null, player, id, assignedName);
    }

    private Verified consume(String serverId, UUID reference, C player, UUID id, String assignedName) {
        if (closed) throw new IllegalStateException("Proxy logins closed");
        expire();
        Attempt attempt = pending.get(serverId);
        if (attempt == null || !Objects.equals(reference, attempt.reference))
            throw new IllegalStateException("Missing or expired proxy login");
        pending.remove(serverId);
        if (reference != null) references.remove(reference);
        attempt.reservation.attach(player, id, assignedName);
        return attempt.verified;
    }

    /** A host may reject a verified login before player attachment. Release only its exact unconsumed reservation. */
    public synchronized void discard(String serverId) {
        Attempt attempt = pending.remove(serverId);
        if (attempt == null) return;
        if (attempt.reference != null) references.remove(attempt.reference);
        attempt.reservation.close();
    }

    /** Also run periodically for clients that leave before the proxy fires a login event. */
    public synchronized int expire() {
        int before = pending.size();
        expire(nanoTime.getAsLong());
        return before - pending.size();
    }

    private void expire(long now) {
        // All attempts share a lifetime, so the first live one ends the scan in insertion order.
        Iterator<Attempt> attempts = pending.values()
            .iterator();
        while (attempts.hasNext()) {
            Attempt attempt = attempts.next();
            if (now - attempt.created < ttlNanos) break;
            attempts.remove();
            if (attempt.reference != null) references.remove(attempt.reference);
            attempt.reservation.close();
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        for (Attempt attempt : pending.values()) attempt.reservation.close();
        pending.clear();
        references.clear();
    }
}
