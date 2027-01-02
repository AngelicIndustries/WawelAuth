package industries.angelic.wawelauth.wawelcore.identity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/** One directory per server. Assignments and reviewed holds persist. Connection reservations are transient. */
public final class ServerNames {

    public interface Store {

        Iterable<Entry> load();

        void save(Entry entry, boolean firstAdmission);

        default Map<String, String> holds() {
            return Collections.emptyMap();
        }
    }

    public static final class Entry {

        public final UUID id;
        public final String issuer;
        public final String original;
        public final String name;

        public Entry(UUID id, String issuer, String original, String name) {
            this.id = Objects.requireNonNull(id);
            this.issuer = Objects.requireNonNull(issuer);
            this.original = Objects.requireNonNull(original);
            this.name = Objects.requireNonNull(name);
        }
    }

    /** The reservation object identifies one connection, including across retries for the same UUID. */
    public final class Reservation implements AutoCloseable {

        public final Entry entry;
        private boolean admitted;

        private Reservation(Entry entry) {
            this.entry = entry;
        }

        public void admit() {
            synchronized (ServerNames.this) {
                if (active.get(entry.id) != this || admitted) throw new IllegalStateException("Inactive reservation");
                Entry previous = byId.get(entry.id);
                if (previous == null || !previous.original.equals(entry.original)) {
                    store.save(entry, previous == null);
                    remember(entry);
                }
                admitted = true;
                pending.remove(storageKey(entry.name));
            }
        }

        public void cancel() {
            synchronized (ServerNames.this) {
                if (!admitted) close();
            }
        }

        /** A late disconnect must never release a newer connection for the same profile. */
        @Override
        public void close() {
            synchronized (ServerNames.this) {
                if (active.remove(entry.id, this) && !admitted) pending.remove(storageKey(entry.name));
            }
        }
    }

    private final Store store;
    private final boolean awaitingReview;
    private final Map<UUID, Entry> byId = new HashMap<>();
    private final Map<String, Entry> byName = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final Map<UUID, Reservation> active = new HashMap<>();
    private final Map<String, String> holds;
    private final UnaryOperator<String> storageKey;
    private final Set<String> assigned = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    private final Set<String> held = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    private final Set<String> pending = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);

    public ServerNames(Store store) {
        this(store, false);
    }

    public ServerNames(Store store, boolean awaitingReview) {
        this(store, awaitingReview, UnaryOperator.identity());
    }

    public ServerNames(Store store, boolean awaitingReview, UnaryOperator<String> storageKey) {
        this.storageKey = storageKey;
        this.awaitingReview = awaitingReview;
        this.store = store;
        for (Entry entry : store.load()) remember(entry);
        holds = Collections.unmodifiableMap(new TreeMap<>(store.holds()));
        for (String name : holds.keySet()) held.add(storageKey(name));
    }

    private void remember(Entry entry) {
        byId.put(entry.id, entry);
        byName.put(entry.name, entry);
        assigned.add(storageKey(entry.name));
    }

    /** Snapshot of admitted names for operator review. Excludes pending reservations. */
    public synchronized Iterable<Entry> entries() {
        return new ArrayList<>(byId.values());
    }

    /** A held name has no owner. It must never resolve to a profile or appear in player lists. */
    public Map<String, String> holds() {
        return holds;
    }

    public synchronized Entry find(String name) {
        return name == null ? null : byName.get(name);
    }

    public synchronized Entry find(UUID id) {
        return byId.get(id);
    }

    public synchronized void logout(UUID id) {
        Reservation current = active.get(id);
        if (current != null && current.admitted) active.remove(id);
    }

    /** A game UUID cannot represent two providers, even with different names. */
    public Reservation reserve(UUID id, String issuer, String original) {
        return reserve(id, issuer, original, name -> false);
    }

    /** A platform may hold additional names in live name-keyed data, such as an unowned team member. */
    public synchronized Reservation reserve(UUID id, String issuer, String original, Predicate<String> occupied) {
        if (awaitingReview)
            throw new IllegalStateException("Server name migration pending. Please contact the server operator.");
        if (id == null || issuer == null
            || issuer.isEmpty()
            || original == null
            || original.trim()
                .isEmpty())
            throw new IllegalArgumentException("Incomplete player identity");
        if (active.containsKey(id)) throw new IllegalStateException("This profile is already connected.");
        Entry previous = byId.get(id);
        if (previous != null && !previous.issuer.equals(issuer))
            throw new IllegalStateException("This profile UUID belongs to a different provider.");
        String name = previous == null ? allocate(original, occupied) : previous.name;
        Reservation reservation = new Reservation(new Entry(id, issuer, original, name));
        active.put(id, reservation);
        pending.add(storageKey(name));
        return reservation;
    }

    /** A shared directory must apply the union of the storage restrictions on its backends. */
    public static UnaryOperator<String> storageRules(boolean ender, boolean galacticraft) {
        return name -> {
            // Station ownership strips dots. EnderStorage uses a literal owner for public channels.
            String key = galacticraft ? name.replace(".", "") : name;
            return ender && "global".equalsIgnoreCase(key) ? "" : key;
        };
    }

    /** Only for collision checks. Never resolve a command or a profile using a mod's lossy spelling. */
    public String storageKey(String name) {
        return storageKey.apply(name);
    }

    public synchronized boolean isAssignedOrReserved(String name) {
        String key = storageKey(name);
        return key.isEmpty() || assigned.contains(key);
    }

    private String allocate(String original, Predicate<String> occupied) {
        for (int i = 1; i > 0; i++) {
            String suffix = i == 1 ? "" : "_" + i;
            int end = Math.min(original.length(), 16 - suffix.length());
            if (Character.isHighSurrogate(original.charAt(end - 1))) end--;
            String name = original.substring(0, end) + suffix;
            String key = storageKey(name);
            if (!key.isEmpty() && !assigned.contains(key)
                && !held.contains(key)
                && !pending.contains(key)
                && !occupied.test(name)) return name;
        }
        throw new IllegalStateException("No available server name.");
    }

}
