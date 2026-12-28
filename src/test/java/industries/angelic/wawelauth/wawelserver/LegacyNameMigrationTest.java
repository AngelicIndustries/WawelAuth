package industries.angelic.wawelauth.wawelserver;

import static industries.angelic.wawelauth.wawelcore.data.ProviderAwareUserListType.JOINED_PLAYERS;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.UUID;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.config.ServerConfig;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteServerNames;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteUserListProviderBindingDAO;

public class LegacyNameMigrationTest {

    private static final String ALPHA = "https://alpha.example/sessionserver";
    private static final String BETA = "https://beta.example/sessionserver";

    @Rule
    public final TemporaryFolder root = new TemporaryFolder();
    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();
    private final ServerConfig config = new ServerConfig();
    private SqliteDatabase db;
    private File state, world, review;

    @Before
    public void setup() throws Exception {
        state = root.newFolder("data");
        world = root.newFolder("world");
        review = new File(state, "server-names-review.json");
        config.setUniquePlayerNames(true);
        config.setFallbackServers(Arrays.asList(provider("Alpha", ALPHA), provider("Beta", BETA)));
        db = new SqliteDatabase(new File(state, "wawelauth.db"));
        db.initialize();
    }

    @After
    public void close() {
        db.close();
    }

    private static FallbackServer provider(String name, String url) {
        FallbackServer server = new FallbackServer();
        server.setName(name);
        server.setSessionServerUrl(url);
        return server;
    }

    private ServerNames open() throws Exception {
        return LegacyNameMigration.open(db, config, state, world, root.getRoot());
    }

    private void cachedTwins() throws Exception {
        String cache = "[{\"uuid\":\"" + first
            + "\",\"name\":\"Jack\"},{\"uuid\":\""
            + second
            + "\",\"name\":\"jack\"}]";
        Files.write(
            root.newFile("usercache.json")
                .toPath(),
            cache.getBytes(StandardCharsets.UTF_8));
    }

    private void pending() throws Exception {
        ServerNames names = open();
        IllegalStateException refusal = assertThrows(
            IllegalStateException.class,
            () -> names.reserve(first, ALPHA, "Jack"));
        assertTrue(
            refusal.getMessage()
                .contains("Server name migration pending"));
        assertFalse(
            new SqliteServerNames(db).load()
                .iterator()
                .hasNext());
    }

    private JsonObject prepareReview() throws Exception {
        cachedTwins();
        SqliteUserListProviderBindingDAO bindings = new SqliteUserListProviderBindingDAO(db);
        bindings.putProviderKey(JOINED_PLAYERS, first, "Alpha");
        bindings.putProviderKey(JOINED_PLAYERS, second, "Beta");
        pending();
        JsonObject report = new JsonParser()
            .parse(new String(Files.readAllBytes(review.toPath()), StandardCharsets.UTF_8))
            .getAsJsonObject();
        assertFalse(
            report.get("approved")
                .getAsBoolean());
        assertEquals(
            2,
            report.getAsJsonArray("players")
                .size());
        for (JsonElement player : report.getAsJsonArray("players")) {
            JsonObject row = player.getAsJsonObject();
            UUID id = UUID.fromString(
                row.get("uuid")
                    .getAsString());
            assertTrue(first.equals(id) || second.equals(id));
            assertEquals(
                first.equals(id) ? "Alpha" : "Beta",
                row.get("provider")
                    .getAsString());
            assertEquals(
                "",
                row.get("name")
                    .getAsString());
            row.addProperty("original", "Jack");
            row.addProperty("name", first.equals(id) ? "Jack" : "Jack_2");
        }
        report.addProperty("approved", true);
        return report;
    }

    private void approve(JsonObject report) throws Exception {
        Files.write(
            review.toPath(),
            report.toString()
                .getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void emptyOrCacheOnlyWorldHasNoReviewOrClaim() throws Exception {
        assertNull(open().find(first));
        cachedTwins();
        assertEquals("Jack", open().reserve(UUID.randomUUID(), BETA, "Jack").entry.name);
        assertFalse(review.exists());
    }

    @Test
    public void previewDoesNotImportOrOverwriteEdits() throws Exception {
        cachedTwins();
        new SqliteUserListProviderBindingDAO(db).putProviderKey(JOINED_PLAYERS, first, "Alpha");
        String message = LegacyNameMigration.preview(db, config, state, world, root.getRoot());
        assertTrue(message.contains("1 player"));
        JsonObject plan = new JsonParser()
            .parse(new String(Files.readAllBytes(review.toPath()), StandardCharsets.UTF_8))
            .getAsJsonObject();
        assertFalse(
            plan.get("approved")
                .getAsBoolean());
        assertEquals(
            1,
            plan.getAsJsonArray("players")
                .size());
        plan.addProperty("approved", true);
        plan.getAsJsonArray("players")
            .get(0)
            .getAsJsonObject()
            .addProperty("name", "Reviewed");
        approve(plan);
        LegacyNameMigration.preview(db, config, state, world, root.getRoot());
        assertNull(new ServerNames(new SqliteServerNames(db)).find(first));
        assertEquals(first, open().find("Reviewed").id);
        assertFalse(review.exists());
    }

    private File equipment(String name) throws Exception {
        File players = new File(world, "playerdata");
        Files.createDirectories(players.toPath());
        File file = new File(players, name);
        Files.write(file.toPath(), name.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private JsonObject previewEquipment() throws Exception {
        String message = LegacyNameMigration.preview(db, config, state, world, root.getRoot());
        assertTrue(message.contains("server-equipment-review.json"));
        File file = new File(state, "server-equipment-review.json");
        return new JsonParser().parse(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8))
            .getAsJsonObject();
    }

    @Test
    public void previewKeepsNameEditsAndFlagsAmbiguousEquipmentEvenWithOnlyAUuidBackup() throws Exception {
        JsonObject edits = prepareReview();
        approve(edits);
        File primary = equipment("Jack.baub");
        equipment("Jack.baubback");
        equipment(second + ".baubback");
        equipment(first + ".tf");
        equipment("JACK.tfback");
        JsonArray groups = previewEquipment().getAsJsonArray("legacy");
        assertEquals(2, groups.size());
        JsonObject baubles = groups.get(0)
            .getAsJsonObject();
        assertEquals(
            "ambiguous",
            baubles.get("status")
                .getAsString());
        assertEquals(
            2,
            baubles.getAsJsonArray("candidates")
                .size());
        assertEquals(
            2,
            baubles.getAsJsonArray("files")
                .size());
        assertEquals(
            1,
            baubles.getAsJsonArray("existingUuidFiles")
                .size());
        assertEquals(
            second + ".baubback",
            baubles.getAsJsonArray("existingUuidFiles")
                .get(0)
                .getAsString());
        JsonObject charm = groups.get(1)
            .getAsJsonObject();
        assertEquals(
            1,
            charm.getAsJsonArray("existingUuidFiles")
                .size());
        assertEquals(
            first + ".tf",
            charm.getAsJsonArray("existingUuidFiles")
                .get(0)
                .getAsString());
        assertEquals("Jack.baub", new String(Files.readAllBytes(primary.toPath()), StandardCharsets.UTF_8));
        assertEquals(edits.toString(), new String(Files.readAllBytes(review.toPath()), StandardCharsets.UTF_8));
        assertNull(new ServerNames(new SqliteServerNames(db)).find(first));
    }

    @Test
    public void equipmentPreviewUsesBothImportedNamesAndRefreshesAfterRemoval() throws Exception {
        approve(prepareReview());
        assertEquals(second, open().find("Jack_2").id);
        File shared = equipment("JACK.tf");
        File assigned = equipment("jack_2.tfback");
        JsonArray groups = previewEquipment().getAsJsonArray("legacy");
        assertEquals(
            "ambiguous",
            groups.get(0)
                .getAsJsonObject()
                .get("status")
                .getAsString());
        JsonObject single = groups.get(1)
            .getAsJsonObject();
        assertEquals(
            "unverified",
            single.get("status")
                .getAsString());
        assertEquals(
            second.toString(),
            single.getAsJsonArray("candidates")
                .get(0)
                .getAsString());
        Files.delete(shared.toPath());
        Files.delete(assigned.toPath());
        assertEquals(
            0,
            previewEquipment().getAsJsonArray("legacy")
                .size());
        assertFalse(review.exists());
    }

    @Test
    public void orphanFilesAndCacheLookupsCannotTriggerMigration() throws Exception {
        cachedTwins();
        equipment("Jack.tfback");
        equipment(first + ".baub");
        equipment("1-1-1-1-1.tf");
        equipment("Jack.tf.tmp");
        JsonObject report = previewEquipment();
        assertEquals(
            2,
            report.getAsJsonArray("legacy")
                .size());
        for (JsonElement group : report.getAsJsonArray("legacy")) assertEquals(
            "unmatched",
            group.getAsJsonObject()
                .get("status")
                .getAsString());
        assertEquals(
            first + ".baub",
            report.getAsJsonArray("unknownUuidFiles")
                .get(0)
                .getAsString());
        assertNull(open().find(first));
        assertFalse(review.exists());
    }

    @Test
    public void previewReportsFailureIfTheEquipmentReportCannotBeReplaced() throws Exception {
        Files.createDirectory(new File(state, "server-equipment-review.json").toPath());
        assertThrows(java.io.IOException.class, this::previewEquipment);
        assertNull(open().find(first));
        assertFalse(review.exists());
    }

    @Test
    public void changedProviderEndpointRequiresFreshReview() throws Exception {
        approve(prepareReview());
        config.setFallbackServers(Arrays.asList(provider("Alpha", BETA), provider("Beta", ALPHA)));
        pending();
    }

    @Test
    public void invalidLastRowCannotPartiallyImport() throws Exception {
        JsonObject report = prepareReview();
        JsonObject last = report.getAsJsonArray("players")
            .get(1)
            .getAsJsonObject();
        last.addProperty("provider", "Unknown");
        approve(report);
        pending();
        JsonArray incomplete = new JsonArray();
        incomplete.add(
            report.getAsJsonArray("players")
                .get(0));
        report.add("players", incomplete);
        approve(report);
        pending();
    }

    @Test
    public void storageFailureRollsBackEarlierRowsAndKeepsTheReview() throws Exception {
        approve(prepareReview());
        db.execute(conn -> {
            try (java.sql.Statement statement = conn.createStatement()) {
                statement.execute(
                    "CREATE TRIGGER fail_second BEFORE INSERT ON server_names "
                        + "WHEN EXISTS(SELECT 1 FROM server_names) BEGIN SELECT RAISE(ABORT, 'fixture'); END");
            }
        });
        pending();
        assertTrue(review.isFile());
    }

    @Test
    public void caseOnlyDifferenceIsStillAConflict() throws Exception {
        JsonObject report = prepareReview();
        report.getAsJsonArray("players")
            .get(0)
            .getAsJsonObject()
            .addProperty("name", "Jack");
        report.getAsJsonArray("players")
            .get(1)
            .getAsJsonObject()
            .addProperty("name", "jack");
        approve(report);
        pending();
    }

    @Test
    public void reservedNameCannotBeReassignedByReview() throws Exception {
        JsonObject report = prepareReview();
        UUID existing = UUID.randomUUID();
        new ServerNames(new SqliteServerNames(db)).reserve(existing, ALPHA, "JACK")
            .admit();
        approve(report);
        ServerNames blocked = open();
        assertEquals(existing, blocked.find("Jack").id);
        assertNull(blocked.find(second));
        assertThrows(IllegalStateException.class, () -> blocked.reserve(second, BETA, "Jack"));
    }

    @Test
    public void approvedAssignmentsSurviveRestartAndKeepTheirIssuer() throws Exception {
        approve(prepareReview());
        ServerNames imported = open();
        assertEquals(first, imported.find("jack").id);
        assertEquals(second, imported.find("Jack_2").id);
        assertEquals(ALPHA, imported.find(first).issuer);
        assertEquals(BETA, imported.find(second).issuer);
        ServerNames restarted = open();
        assertThrows(IllegalStateException.class, () -> restarted.reserve(first, BETA, "Jack"));
        assertEquals("Jack_2", restarted.reserve(second, BETA, "Renamed").entry.name);
        assertEquals("Jack_3", restarted.reserve(UUID.randomUUID(), ALPHA, "Jack").entry.name);
        assertEquals(first, restarted.find("Jack").id);
    }
}
