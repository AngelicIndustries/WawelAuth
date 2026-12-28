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

import com.google.gson.Gson;

import industries.angelic.wawelauth.WawelAuth;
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

/** Old saves identify players by UUID. Neither the cache nor the last provider label proves name ownership. */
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

    private static final class Review {

        String instructions = "Check each UUID and provider. Set original to the provider username and name to the unique server name. "
            + "Enable uniquePlayerNames, set approved to true and restart.";
        boolean approved;
        Map<String, String> providers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        List<Player> players = new ArrayList<>();
    }

    private final Map<UUID, Player> missing = new TreeMap<>();
    private final Map<UUID, String> local = new HashMap<>();
    private final Review plan = new Review();
    private final ServerNames directory;

    /** Preview on the old policy. Never replace an operator's work or apply an approval to a live directory. */
    static String preview(SqliteDatabase db, ServerConfig config, File stateDir, File world, File root)
        throws IOException {
        ServerNames directory = new ServerNames(new SqliteServerNames(db));
        LegacyNameMigration migration = new LegacyNameMigration(directory, db, config, world, root);
        String names = migration.previewNames(new File(stateDir, REVIEW));
        LegacyEquipmentReview equipment = new LegacyEquipmentReview();
        for (Entry entry : directory.entries()) equipment.record(entry.id, entry.original, entry.name);
        for (Player player : migration.plan.players) equipment.record(player.uuid, player.hints.toArray(new String[0]));
        return names + " " + equipment.preview(world, stateDir);
    }

    private String previewNames(File file) throws IOException {
        if (file.exists()) return "Keeping the existing review in " + file;
        if (missing.isEmpty()) return "No saved players need a server name.";
        JsonConfigIO.saveChecked(file, plan);
        long issues = plan.players.stream()
            .filter(player -> !player.issues.isEmpty())
            .count();
        int count = missing.size();
        return "Review " + count + (count == 1 ? " player" : " players") + " (" + issues + " flagged) in " + file;
    }

    static ServerNames open(SqliteDatabase db, ServerConfig config, File stateDir, File world, File root) {
        SqliteServerNames store = new SqliteServerNames(db);
        ServerNames directory = new ServerNames(store);
        File file = new File(stateDir, REVIEW);
        try {
            LegacyNameMigration migration = new LegacyNameMigration(directory, db, config, world, root);
            if (migration.missing.isEmpty()) return directory;
            if (!file.exists()) JsonConfigIO.saveChecked(file, migration.plan);
            Review review;
            try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
                review = new Gson().fromJson(reader, Review.class);
            }
            if (review != null && review.approved) {
                List<Entry> entries = migration.validate(review);
                db.runInTransaction(() -> entries.forEach(entry -> store.save(entry, true)));
                WawelAuth.LOG.info(
                    "Imported {} reviewed server {}. Existing assignments are unchanged.",
                    entries.size(),
                    entries.size() == 1 ? "name" : "names");
                if (!file
                    .renameTo(new File(stateDir, "server-names-imported-" + System.currentTimeMillis() + ".json"))) {
                    WawelAuth.LOG.warn("Archive the completed review manually: {}", file);
                }
                return new ServerNames(store);
            }
        } catch (IOException | RuntimeException problem) {
            WawelAuth.LOG.error("Cannot complete server name migration", problem);
        }
        WawelAuth.LOG.error(
            "Server name migration pending. Joins are paused. Review {}, approve the assignments and restart.",
            file);
        return new ServerNames(store, true);
    }

    private LegacyNameMigration(ServerNames directory, SqliteDatabase db, ServerConfig config, File world, File root)
        throws IOException {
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
        if (missing.isEmpty()) return;
        db.execute(conn -> {
            try (Statement sql = conn.createStatement();
                ResultSet rows = sql.executeQuery("SELECT uuid, name FROM profiles")) {
                while (rows.next()) {
                    UUID id = UUID.fromString(rows.getString(1));
                    if (missing.containsKey(id)) local.put(id, rows.getString(2));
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
            for (String name : player.hints) claims.merge(name, 1, Integer::sum);
        }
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
                if (claims.get(name) > 1 || directory.find(name) != null) {
                    player.issues.add("Name already assigned or shared: " + name);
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
            if (directory.find(player.name) != null || !names.add(player.name))
                throw new IllegalArgumentException("Duplicate server name " + player.name);
            result.add(new Entry(player.uuid, issuer, player.original, player.name));
        }
        if (!missing.isEmpty()) throw new IllegalArgumentException(
            "Review is missing players. Move it aside and restart to regenerate it.");
        return result;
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
