package industries.angelic.wawelauth.wawelserver;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.UnaryOperator;

import com.google.gson.Gson;

import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.compat.HqmLegacyNames;
import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.config.JsonConfigIO;
import industries.angelic.wawelauth.wawelcore.config.ServerConfig;
import industries.angelic.wawelauth.wawelcore.data.ProviderAwareUserListType;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames.Entry;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteServerNames;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteUserListProviderBindingDAO;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;

/** Review saved UUIDs and unclaimed mod names together. A name or cache hit alone never proves ownership. */
final class LegacyNameMigration {

    private static final String REVIEW = "server-names-review.json";

    private static final class Player {

        final UUID uuid;
        final Set<String> hints = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        String provider;
        String original = "";
        String name = "";
        final List<String> issues = new ArrayList<>();

        Player(UUID uuid, String provider) {
            this.uuid = uuid;
            this.provider = provider == null ? "" : provider;
        }
    }

    private static final class LegacyName {

        final String name;
        final String source;
        String uuid = "";
        String original = "";
        String provider = "";

        LegacyName(String name, String source) {
            this.name = name;
            this.source = source;
        }
    }

    private static final class Review {

        String instructions = "Check each UUID and provider. Set original to the provider username and name to the unique server name. "
            + "For each legacyNames row, leave uuid, original and provider empty to reserve it. "
            + "To assign it, copy the verified UUID from players and set that player's name to the exact legacy spelling. "
            + "For a Galacticraft station owner only, the assigned name may include dots removed from the saved spelling. "
            + "For owners absent from players, supply all three fields. "
            + "Resolve returning owners before they join. Even a suffixed assignment cannot be moved later. "
            + "Enable uniquePlayerNames, set approved to true and restart.";
        boolean approved;
        Map<String, String> providers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        List<Player> players = new ArrayList<>();
        List<LegacyName> legacyNames = new ArrayList<>();
    }

    private final Map<UUID, Player> missing = new TreeMap<>();
    private final Map<UUID, String> local = new HashMap<>();
    private final Map<String, String> legacy = new TreeMap<>();
    private final Review plan = new Review();
    private final ServerNames directory;

    /** Preview on the old policy. Never replace an operator's work or apply an approval to a live directory. */
    static String preview(SqliteDatabase db, ServerConfig config, File stateDir, File world, File root,
        UnaryOperator<String> storageKey) throws IOException {
        ServerNames directory = new ServerNames(new SqliteServerNames(db), false, storageKey);
        LegacyNameMigration migration = new LegacyNameMigration(directory, db, world, root);
        migration.prepareReview(db, config);
        String names = migration.previewNames(new File(stateDir, REVIEW));
        LegacyEquipmentReview equipment = new LegacyEquipmentReview();
        for (Entry entry : directory.entries()) equipment.record(entry.id, entry.original, entry.name);
        for (Player player : migration.plan.players) equipment.record(player.uuid, player.hints.toArray(new String[0]));
        return names + " " + equipment.preview(world, stateDir);
    }

    private String previewNames(File file) throws IOException {
        if (file.exists()) return "Keeping the existing review in " + file;
        if (missing.isEmpty() && legacy.isEmpty()) return "No saved players need a server name.";
        JsonConfigIO.saveChecked(file, plan);
        long issues = plan.players.stream()
            .filter(player -> !player.issues.isEmpty())
            .count();
        int count = missing.size();
        return "Review " + count
            + (count == 1 ? " player" : " players")
            + " ("
            + issues
            + " flagged) and "
            + legacy.size()
            + " legacy names in "
            + file;
    }

    static ServerNames open(SqliteDatabase db, ServerConfig config, File stateDir, File world, File root,
        UnaryOperator<String> storageKey) {
        SqliteServerNames store = new SqliteServerNames(db);
        ServerNames directory = new ServerNames(store, false, storageKey);
        // A mod may have been installed after these names were permanently assigned.
        Map<String, String> existing = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Entry entry : directory.entries()) {
            String key = directory.storageKey(entry.name);
            String other = existing.putIfAbsent(key, entry.name);
            if (key.isEmpty()) WawelAuth.LOG.warn(
                "Assigned name {} conflicts with a reserved mod storage key. Review existing ownership.",
                entry.name);
            else if (other != null) WawelAuth.LOG.warn(
                "Assigned names {} and {} share a mod storage key. Review existing ownership.",
                other,
                entry.name);
        }
        File file = new File(stateDir, REVIEW);
        try {
            LegacyNameMigration migration = new LegacyNameMigration(directory, db, world, root);
            boolean required = !migration.missing.isEmpty() || !migration.legacy.equals(directory.holds());
            // A fresh preview can resolve earlier holds. A draft alone must not pause a running directory.
            if (!required && (migration.legacy.isEmpty() || !file.exists())) return directory;
            migration.prepareReview(db, config);
            if (!file.exists()) JsonConfigIO.saveChecked(file, migration.plan);
            Review review;
            try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
                review = new Gson().fromJson(reader, Review.class);
            }
            if (!required && review != null && !review.approved) return directory;
            if (review != null && review.approved) {
                List<Entry> entries = migration.validate(review);
                db.runInTransaction(() -> {
                    entries.forEach(entry -> store.save(entry, true));
                    store.replaceHolds(migration.legacy);
                });
                WawelAuth.LOG.info(
                    "Imported {} reviewed server {}. Reserved {} unresolved names.",
                    entries.size(),
                    entries.size() == 1 ? "name" : "names",
                    migration.legacy.size());
                if (!file
                    .renameTo(new File(stateDir, "server-names-imported-" + System.currentTimeMillis() + ".json"))) {
                    WawelAuth.LOG.warn("Archive the completed review manually: {}", file);
                }
                return new ServerNames(store, false, storageKey);
            }
        } catch (IOException | RuntimeException problem) {
            WawelAuth.LOG.error("Cannot complete server name migration", problem);
        }
        WawelAuth.LOG.error(
            "Server name migration pending. Joins are paused. Review {}, approve the assignments and restart.",
            file);
        return new ServerNames(store, true, storageKey);
    }

    private LegacyNameMigration(ServerNames directory, SqliteDatabase db, File world, File root) throws IOException {
        this.directory = directory;
        Map<UUID, String> joined = new SqliteUserListProviderBindingDAO(db)
            .findAllProviderKeys(ProviderAwareUserListType.JOINED_PLAYERS);
        for (Map.Entry<UUID, String> row : joined.entrySet()) {
            UUID id = row.getKey();
            if (directory.find(id) == null) missing.put(id, new Player(id, row.getValue()));
        }
        LegacyPlayerFiles.collect(world, root, id -> directory.find(id) == null, (id, name) -> {
            if (name == null) missing.computeIfAbsent(id, key -> new Player(key, null));
            else if (missing.containsKey(id)) missing.get(id).hints.add(name);
        });
        legacy.putAll(directory.holds());
        HqmLegacyNames.collect(world, name -> recordLegacy("HQM", name));
        LegacyStorageNames.collect(world, this::recordLegacy);
        LegacyAccessNames.collect(world, this::recordLegacy);
        LegacyIndexNames.collect(world, this::recordLegacy);
        LegacyRegionNames.collect(world, this::recordLegacy);
    }

    private void recordLegacy(String source, String name) {
        // A returning dotted name already owns this spelling in Galacticraft only.
        if (LegacyAccessNames.STATION_OWNER.equals(source) && directory.isAssignedOrReserved(name)) return;
        // reserve() can allocate unusual provider names that are invalid as manual assignments. Hold those too.
        if (name != null && !name.isEmpty() && name.length() <= 16 && directory.find(name) == null)
            legacy.merge(name, source, (existing, next) -> {
                for (String prior : existing.split(", ")) if (prior.equals(next)) return existing;
                return existing + ", " + next;
            });
    }

    private void prepareReview(SqliteDatabase db, ServerConfig config) {
        if (missing.isEmpty() && legacy.isEmpty()) return;
        legacy.forEach((name, source) -> plan.legacyNames.add(new LegacyName(name, source)));
        db.execute(conn -> {
            try (Statement sql = conn.createStatement();
                ResultSet rows = sql.executeQuery("SELECT uuid, name FROM profiles")) {
                while (rows.next()) {
                    UUID id = UUID.fromString(rows.getString(1));
                    if (!legacy.isEmpty() || missing.containsKey(id)) local.put(id, rows.getString(2));
                }
            }
        });
        plan.providers.put("local", "local");
        for (FallbackServer server : config.getFallbackServers()) {
            if (server == null || !server.isEnabled() || server.getName() == null) continue;
            String key = ProviderEndpoint.configuredKey(server.getSessionServerUrl());
            String label = server.getName()
                .trim();
            if (key != null && !label.isEmpty()) plan.providers.merge(label, key, (a, b) -> "");
        }
        plan.providers.values()
            .removeIf(String::isEmpty);
        Map<String, Integer> claims = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Player player : missing.values()) {
            String profile = local.get(player.uuid);
            if (profile != null) {
                player.hints.add(profile);
                if (player.provider.isEmpty()) player.provider = "local";
            }
            for (String name : player.hints) claims.merge(directory.storageKey(name), 1, Integer::sum);
        }
        Set<String> reserved = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String name : legacy.keySet()) reserved.add(directory.storageKey(name));
        for (Player player : missing.values()) {
            plan.players.add(player);
            if (!plan.providers.containsKey(player.provider)) player.issues.add("Choose a configured provider");
            if (local.containsKey(player.uuid) != "local".equalsIgnoreCase(player.provider))
                player.issues.add("Check the local profile and recorded provider");
            if (player.hints.size() == 1) {
                player.original = player.hints.iterator()
                    .next();
                player.name = player.original;
            } else {
                player.original = local.getOrDefault(player.uuid, "");
                player.issues.add(player.hints.isEmpty() ? "No recorded name" : "Different names on record");
            }
            for (String name : player.hints) {
                String key = directory.storageKey(name);
                if (directory.isAssignedOrReserved(name) || claims.get(key) > 1 || reserved.contains(key)) {
                    player.issues.add("Name already assigned, reserved or shared: " + name);
                    player.name = "";
                }
            }
        }
    }

    private List<Entry> validate(Review review) {
        if (!plan.providers.equals(review.providers)) throw new IllegalArgumentException(
            "Providers changed. Move the review aside and restart to regenerate it.");
        List<Entry> result = new ArrayList<>();
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (Player player : review.players) {
            Player prior = missing.remove(player.uuid);
            if (prior == null) throw new IllegalArgumentException("Unknown or repeated UUID " + player.uuid);
            String issuer = plan.providers.get(player.provider);
            String recorded = plan.providers.get(prior.provider);
            if (issuer == null || (recorded != null && !recorded.equals(issuer))
                || "local".equals(issuer) != local.containsKey(player.uuid))
                throw new IllegalArgumentException("Check provider for " + player.uuid);
            if (!validName(player.name) || !validName(player.original))
                throw new IllegalArgumentException("Check original and server name for " + player.uuid);
            if (directory.isAssignedOrReserved(player.name) || !names.add(directory.storageKey(player.name)))
                throw new IllegalArgumentException("Duplicate server name " + player.name);
            result.add(new Entry(player.uuid, issuer, player.original, player.name));
        }
        if (!missing.isEmpty()) throw new IllegalArgumentException(
            "Review is missing players. Move it aside and restart to regenerate it.");
        validateLegacy(review, result, names);
        return result;
    }

    /** Remove only explicitly assigned names from the set of holds, never infer a link from spelling. */
    private void validateLegacy(Review review, List<Entry> result, Set<String> names) {
        Map<UUID, Entry> players = new HashMap<>();
        for (Entry entry : result) players.put(entry.id, entry);
        Set<String> seen = new TreeSet<>();
        for (LegacyName row : review.legacyNames) {
            if (!seen.add(row.name) || !row.source.equals(legacy.get(row.name)))
                throw new IllegalArgumentException("Unknown or repeated legacy name " + row.name);
            if (row.uuid.isEmpty() && row.provider.isEmpty() && row.original.isEmpty()) continue;
            UUID id = LegacyPlayerFiles.parseId(row.uuid);
            if (id == null || !validName(row.name)
                || directory.isAssignedOrReserved(row.name)
                || directory.find(id) != null) throw new IllegalArgumentException("Check legacy owner for " + row.name);
            Entry player = players.get(id);
            if (player != null) {
                boolean station = LegacyAccessNames.STATION_OWNER.equals(row.source)
                    && directory.storageKey(player.name)
                        .equals(row.name);
                if ((!player.name.equals(row.name) && !station) || !row.provider.isEmpty() || !row.original.isEmpty())
                    throw new IllegalArgumentException("Check player assignment for " + row.name);
            } else {
                String issuer = plan.providers.get(row.provider);
                if (issuer == null || "local".equals(issuer) != local.containsKey(id)
                    || !validName(row.original)
                    || !names.add(directory.storageKey(row.name)))
                    throw new IllegalArgumentException("Check legacy assignment for " + row.name);
                Entry owner = new Entry(id, issuer, row.original, row.name);
                result.add(owner);
                players.put(id, owner);
            }
            legacy.remove(row.name);
        }
        if (seen.size() != plan.legacyNames.size()) throw new IllegalArgumentException(
            "Legacy roster changed. Move the review aside and restart to regenerate it.");
        for (String held : legacy.keySet()) {
            if (names.contains(directory.storageKey(held)))
                throw new IllegalArgumentException("Server name still reserved: " + held);
        }
    }

    private static boolean validName(String name) {
        return name != null && !name.isEmpty()
            && name.length() <= 16
            && name.indexOf('@') < 0
            && name.codePoints()
                .noneMatch(
                    c -> Character.isISOControl(c) || Character.isWhitespace(c)
                        || Character.getType(c) == Character.SURROGATE);
    }
}
