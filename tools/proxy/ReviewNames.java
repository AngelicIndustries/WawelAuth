import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.UnaryOperator;

import industries.angelic.wawelauth.wawelcore.identity.ServerNames;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;

/** Offline comparison of complete, closed snapshots. Does not create or migrate a database. */
public final class ReviewNames {
    private record Owner(String server, UUID id, String issuer, String name) {
        String label() {
            return server + "/" + name + " (" + id + ")";
        }
    }

    private final Map<UUID, Owner> ids = new HashMap<>();
    private final Map<String, Owner> names = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final Map<String, String> holds = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final UnaryOperator<String> storageKey;
    private final boolean inventory;
    private int conflicts;

    private ReviewNames(boolean ender, boolean galacticraft, boolean inventory) {
        this.inventory = inventory;
        storageKey = ServerNames.storageRules(ender, galacticraft);
    }

    // plan.py consumes these rows. Keep canonical endpoint and storage comparisons in one place.
    private static void row(String... fields) {
        for (String field : fields) {
            if (field == null || field.isBlank() || field.chars().anyMatch(Character::isISOControl))
                throw new IllegalArgumentException("Invalid inventory field");
        }
        System.out.println(String.join("\t", fields));
    }

    private void conflict(String reason, String source) {
        if (inventory) row("conflict", reason, source);
        else System.out.println(reason + "  " + source);
        conflicts++;
    }

    private void owner(Owner owner) {
        Owner previous = ids.putIfAbsent(owner.id(), owner);
        if (previous != null) {
            String pair = previous.label() + " and " + owner.label();
            if (!previous.issuer().equals(owner.issuer())) conflict("Different issuers for UUID", pair);
            if (!previous.name().equals(owner.name())) conflict("Different assigned names for UUID", pair);
        }
        String key = storageKey.apply(owner.name());
        if (key.isEmpty()) {
            conflict("Reserved storage name", owner.label());
            return;
        }
        Owner other = names.putIfAbsent(key, owner);
        if (other != null && !other.id().equals(owner.id())) {
            conflict("Shared storage name", other.label() + " and " + owner.label());
        }
    }

    private void read(String server, Path snapshot, String local) throws Exception {
        Path file = snapshot.toRealPath();
        if (!Files.isRegularFile(file)) throw new IllegalArgumentException("Expected a snapshot for " + server);
        for (String suffix : new String[]{"-journal", "-wal", "-shm"}) {
            if (Files.exists(Path.of(file + suffix))) throw new IllegalArgumentException("Use a closed backup for " + server);
        }
        String uri = "jdbc:sqlite:" + file.toUri().toASCIIString() + "?mode=ro&immutable=1";
        try (var db = DriverManager.getConnection(uri); var query = db.createStatement()) {
            query.execute("PRAGMA query_only=ON");
            String owners = "SELECT profile_uuid, issuer, name" + (inventory ? ", original" : "");
            try (var rows = query.executeQuery(owners + " FROM server_names ORDER BY name")) {
                while (rows.next()) {
                    UUID id = UUID.fromString(rows.getString(1));
                    if (!id.toString().equalsIgnoreCase(rows.getString(1)))
                        throw new IllegalArgumentException("Invalid UUID on " + server);
                    String recorded = rows.getString(2);
                    String issuer = "local".equals(recorded) ? local : ProviderEndpoint.key(recorded);
                    if (issuer == null) {
                        conflict("Unmapped issuer", server + "/" + id);
                        issuer = "unmapped:" + server;
                    }
                    if (inventory) row("owner", server, id.toString(), issuer, rows.getString(4),
                        rows.getString(3), "local".equals(recorded) ? "local" : "external");
                    owner(new Owner(server, id, issuer, rows.getString(3)));
                }
            }
            if (inventory) {
                try (var rows = query.executeQuery("SELECT profile_uuid, list_type, provider_key "
                        + "FROM user_list_provider_bindings ORDER BY profile_uuid, list_type")) {
                    while (rows.next()) row("binding", server, rows.getString(1), rows.getString(2), rows.getString(3));
                }
            }
            String columns = inventory ? "name, source" : "name";
            try (var rows = query.executeQuery("SELECT " + columns + " FROM server_name_holds ORDER BY name")) {
                while (rows.next()) {
                    String name = rows.getString(1);
                    if (inventory) row("hold", server, name, rows.getString(2));
                    String key = storageKey.apply(name);
                    if (key.isEmpty()) conflict("Reserved hold", server + "/" + name);
                    else holds.merge(key, server + "/" + name, (a, b) -> a + ", " + b);
                }
            }
        }
    }

    public static void main(String[] args) throws Exception {
        boolean ender = false, galacticraft = false, inventory = false;
        Map<String, Path> snapshots = new LinkedHashMap<>();
        Map<String, String> locals = new HashMap<>();
        for (String arg : args) {
            if (arg.equals("--inventory")) inventory = true;
            else if (arg.equals("--enderstorage")) ender = true;
            else if (arg.equals("--galacticraft")) galacticraft = true;
            else {
                boolean mapping = arg.startsWith("--local=");
                String[] parts = (mapping ? arg.substring(8) : arg).split("=", 2);
                if (parts.length != 2 || !parts[0].matches("[A-Za-z0-9_-]+") || parts[1].isBlank())
                    throw new IllegalArgumentException("Expected server=backup.db or --local=server=sessionURL");
                String server = parts[0];
                if (mapping) {
                    String endpoint = ProviderEndpoint.key(parts[1]);
                    if (endpoint == null || locals.putIfAbsent(server, endpoint) != null)
                        throw new IllegalArgumentException("Invalid or duplicate local mapping for " + server);
                } else if (snapshots.putIfAbsent(server, Path.of(parts[1])) != null) {
                    throw new IllegalArgumentException("Duplicate server " + server);
                }
            }
        }
        if (snapshots.isEmpty() || !snapshots.keySet().containsAll(locals.keySet()))
            throw new IllegalArgumentException("Supply named snapshots for all servers");
        Class.forName("org.sqlite.JDBC");
        ReviewNames review = new ReviewNames(ender, galacticraft, inventory);
        for (var entry : snapshots.entrySet()) {
            review.read(entry.getKey(), entry.getValue(), locals.get(entry.getKey()));
        }
        review.holds.forEach((key, sources) -> {
            Owner owner = review.names.get(key);
            if (owner != null) review.conflict("Assigned name on hold", owner.label() + " and " + sources);
            else if (!review.inventory) System.out.println("Keep hold  " + sources);
        });
        if (inventory) row("summary", Integer.toString(snapshots.size()), Integer.toString(review.conflicts));
        else System.out.printf("%d servers, %d UUIDs, %d held keys, %d conflicts%n",
            snapshots.size(), review.ids.size(), review.holds.size(), review.conflicts);
        if (review.conflicts > 0) System.exit(2);
    }
}
