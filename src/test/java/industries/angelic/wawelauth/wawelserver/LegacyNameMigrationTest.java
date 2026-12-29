package industries.angelic.wawelauth.wawelserver;

import static industries.angelic.wawelauth.wawelcore.data.ProviderAwareUserListType.JOINED_PLAYERS;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.UUID;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import industries.angelic.wawelauth.compat.HqmLegacyNames;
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
        HqmLegacyNames.clear();
        db.close();
    }

    private static FallbackServer provider(String name, String url) {
        FallbackServer server = new FallbackServer();
        server.setName(name);
        server.setSessionServerUrl(url);
        return server;
    }

    private ServerNames open() throws Exception {
        return LegacyNameMigration
            .open(db, config, state, world, root.getRoot(), LegacyStorageNames.rules(false, false));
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
        String message = LegacyNameMigration
            .preview(db, config, state, world, root.getRoot(), LegacyStorageNames.rules(false, false));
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
        LegacyNameMigration.preview(db, config, state, world, root.getRoot(), LegacyStorageNames.rules(false, false));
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
        String message = LegacyNameMigration
            .preview(db, config, state, world, root.getRoot(), LegacyStorageNames.rules(false, false));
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
    public void researchConflictsAreReportedSeparatelyFromEquipment() throws Exception {
        approve(prepareReview());
        assertEquals(second, open().find("Jack_2").id);
        equipment("Jack_2.baub");
        equipment("Jack_2.thaum");
        equipment("Jack_2.thaumback");
        equipment(second + ".thaumback");
        JsonArray groups = previewEquipment().getAsJsonArray("legacy");
        assertEquals(2, groups.size());
        assertEquals(
            0,
            groups.get(0)
                .getAsJsonObject()
                .getAsJsonArray("existingUuidFiles")
                .size());
        JsonObject research = groups.get(1)
            .getAsJsonObject();
        assertEquals(
            2,
            research.getAsJsonArray("files")
                .size());
        assertEquals(
            second.toString(),
            research.getAsJsonArray("candidates")
                .get(0)
                .getAsString());
        assertEquals(
            second + ".thaumback",
            research.getAsJsonArray("existingUuidFiles")
                .get(0)
                .getAsString());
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
    public void previewListsGalacticraftKeysWithoutMixingOtherEquipmentOrClaimingThem() throws Exception {
        prepareReview();
        equipment(second + ".baub");
        File file = new File(root.newFolder("world", "data"), "GCInv_savefile.dat");
        NBTTagCompound saved = new NBTTagCompound();
        NBTTagCompound data = new NBTTagCompound();
        data.setTag("jack", new NBTTagList());
        data.setTag(first.toString(), new NBTTagList());
        saved.setTag("data", data);
        try (FileOutputStream stream = new FileOutputStream(file)) {
            CompressedStreamTools.writeCompressed(saved, stream);
        }
        byte[] before = Files.readAllBytes(file.toPath());
        JsonArray groups = previewEquipment().getAsJsonArray("legacy");
        assertEquals(1, groups.size());
        JsonObject group = groups.get(0)
            .getAsJsonObject();
        assertEquals(
            "ambiguous",
            group.get("status")
                .getAsString());
        assertEquals(
            "data/GCInv_savefile.dat#jack",
            group.getAsJsonArray("files")
                .get(0)
                .getAsString());
        JsonArray conflicts = group.getAsJsonArray("existingUuidFiles");
        assertEquals(1, conflicts.size());
        assertEquals(
            "data/GCInv_savefile.dat#" + first,
            conflicts.get(0)
                .getAsString());
        assertTrue(Arrays.equals(before, Files.readAllBytes(file.toPath())));
        pending();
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

    private void roster(String... names) {
        HqmLegacyNames.loaded(world, false, new HashSet<>(Arrays.asList(names)), Collections.emptyList());
    }

    private JsonObject readReview() throws Exception {
        return new JsonParser().parse(new String(Files.readAllBytes(review.toPath()), StandardCharsets.UTF_8))
            .getAsJsonObject();
    }

    private static JsonObject legacy(JsonObject report, int index) {
        return report.getAsJsonArray("legacyNames")
            .get(index)
            .getAsJsonObject();
    }

    @Test
    public void sharedLegacyNameIsReviewedOnceAndStillHeldAfterRestart() throws Exception {
        roster("Jack");
        File frequencies = new File(root.newFolder("world", "RedstoneEther"), "fprop.dat");
        Files.write(frequencies.toPath(), "17.owner=Jack".getBytes(StandardCharsets.UTF_8));
        pending();
        JsonObject report = readReview();
        assertEquals(
            1,
            report.getAsJsonArray("legacyNames")
                .size());
        assertEquals(
            "HQM, WR-CBE",
            legacy(report, 0).get("source")
                .getAsString());
        report.addProperty("approved", true);
        approve(report);
        assertEquals("Jack_2", open().reserve(first, ALPHA, "Jack").entry.name);
        assertEquals(Collections.singletonMap("Jack", "HQM, WR-CBE"), open().holds());
        assertFalse(review.exists());
    }

    private ServerNames withStations() {
        return LegacyNameMigration
            .open(db, config, state, world, root.getRoot(), LegacyStorageNames.rules(false, true));
    }

    @Test
    public void stationOwnerNeedsExplicitLinkBeforeADottedAssignment() throws Exception {
        LegacyAccessNamesTest.station(new File(root.newFolder("world", "data"), "spacestation_4.dat"), "Jack");
        cachedTwins();
        new SqliteUserListProviderBindingDAO(db).putProviderKey(JOINED_PLAYERS, first, "Alpha");
        withStations();
        JsonObject report = readReview();
        JsonObject player = report.getAsJsonArray("players")
            .get(0)
            .getAsJsonObject();
        player.addProperty("name", "J.ack");
        report.addProperty("approved", true);
        approve(report);
        assertThrows(IllegalStateException.class, () -> withStations().reserve(second, BETA, "Jack"));
        legacy(report, 0).addProperty("uuid", first.toString());
        approve(report);
        assertEquals("J.ack", withStations().find(first).name);
        ServerNames names = withStations();
        assertNull(names.find("Jack"));
        assertEquals("Jack_2", names.reserve(second, BETA, "Jack").entry.name);
        assertFalse(review.exists());
    }

    @Test
    public void heldNamesStayUnavailableWithoutModDataAndCanBeReviewedAgain() throws Exception {
        cachedTwins();
        roster("Jack", "Jack_2");
        pending();
        JsonObject report = readReview();
        assertEquals(
            0,
            report.getAsJsonArray("players")
                .size());
        assertEquals(
            "",
            legacy(report, 0).get("uuid")
                .getAsString());
        report.addProperty("approved", true);
        approve(report);
        assertEquals(
            2,
            open().holds()
                .size());
        HqmLegacyNames.clear();
        ServerNames names = open();
        assertFalse(review.exists());
        assertNull(names.find("jack"));
        assertFalse(
            names.entries()
                .iterator()
                .hasNext());
        assertEquals("jAcK_3", names.reserve(second, BETA, "jAcK").entry.name);
        LegacyNameMigration.preview(db, config, state, world, root.getRoot(), LegacyStorageNames.rules(false, false));
        assertEquals("Jack_3", open().reserve(first, ALPHA, "Jack").entry.name);
        report = readReview();
        JsonObject owner = legacy(report, 0);
        owner.addProperty("uuid", first.toString());
        owner.addProperty("provider", "Alpha");
        owner.addProperty("original", "Renamed");
        report.addProperty("approved", true);
        approve(report);
        assertEquals("Jack", open().reserve(first, ALPHA, "Renamed").entry.name);
        assertEquals(Collections.singletonMap("Jack_2", "HQM"), open().holds());
        assertThrows(IllegalStateException.class, () -> open().reserve(first, BETA, "Jack"));
        assertEquals("Jack_3", open().reserve(second, BETA, "Jack").entry.name);
    }

    @Test
    public void savedPlayerRequiresExplicitLinkToExactLegacySpelling() throws Exception {
        cachedTwins();
        roster("jack");
        new SqliteUserListProviderBindingDAO(db).putProviderKey(JOINED_PLAYERS, first, "Alpha");
        pending();
        JsonObject report = readReview();
        JsonObject player = report.getAsJsonArray("players")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            "",
            player.get("name")
                .getAsString());
        player.addProperty("name", "Jack");
        report.addProperty("approved", true);
        approve(report);
        pending();
        legacy(report, 0).addProperty("uuid", first.toString());
        approve(report);
        pending();
        player.addProperty("name", "jack");
        approve(report);
        assertEquals(first, open().find("jack").id);
        assertEquals("jack", open().find(first).name);
        assertFalse(review.exists());
        assertTrue(
            open().holds()
                .isEmpty());
    }

    @Test
    public void rejectsChangedRosterIncompleteOwnersAndReusedIds() throws Exception {
        roster("Jack", "Jill");
        pending();
        JsonObject report = readReview();
        report.addProperty("approved", true);
        approve(report);
        roster("Jack", "Jim");
        pending();
        roster("Jack", "Jill");
        JsonObject owner = legacy(report, 0);
        owner.addProperty("uuid", first.toString());
        approve(report);
        pending();
        owner.addProperty("provider", "local");
        owner.addProperty("original", "Jack");
        approve(report);
        pending();
        owner.addProperty("provider", "Alpha");
        JsonObject other = legacy(report, 1);
        other.addProperty("uuid", first.toString());
        other.addProperty("original", "Jill");
        other.addProperty("provider", "Beta");
        approve(report);
        pending();
        assertTrue(
            new SqliteServerNames(db).holds()
                .isEmpty());
    }

    @Test
    public void holdStorageFailureRollsBackNewOwner() throws Exception {
        roster("Jack", "Jill");
        pending();
        JsonObject report = readReview();
        report.addProperty("approved", true);
        JsonObject owner = legacy(report, 0);
        owner.addProperty("uuid", first.toString());
        owner.addProperty("provider", "Alpha");
        owner.addProperty("original", "Jack");
        approve(report);
        db.execute(conn -> {
            try (java.sql.Statement statement = conn.createStatement()) {
                statement.execute(
                    "CREATE TRIGGER fail_hold BEFORE INSERT ON server_name_holds "
                        + "BEGIN SELECT RAISE(ABORT, 'fixture'); END");
            }
        });
        pending();
        assertTrue(review.isFile());
        assertTrue(
            new SqliteServerNames(db).holds()
                .isEmpty());
    }

    @Test
    public void regionHintsRequireReviewAndSurviveRemovalAsHolds() throws Exception {
        File snapshot = new File(world, "wawelauth-region-owners.json");
        Files.write(
            snapshot.toPath(),
            ("{\"format\":\"wa-region-owners-v1\",\"ChickenChunks\":[\"Jack\"],"
                + "\"PortalGun\":[\"Jack\",\"Jack_2\"]}").getBytes(StandardCharsets.UTF_8));
        pending();
        JsonObject plan = readReview();
        assertEquals(
            "ChickenChunks, PortalGun",
            legacy(plan, 0).get("source")
                .getAsString());
        assertEquals(
            "",
            legacy(plan, 0).get("uuid")
                .getAsString());
        plan.addProperty("approved", true);
        approve(plan);
        assertEquals(
            2,
            open().holds()
                .size());
        Files.delete(snapshot.toPath());
        assertEquals("jAcK_3", open().reserve(first, ALPHA, "jAcK").entry.name);
    }

    @Test
    public void partialRegionExportCannotPublishAReview() throws Exception {
        File snapshot = new File(world, "wawelauth-region-owners.json");
        for (String bad : Arrays.asList(
            "{}",
            "{\"format\":\"wa-region-owners-v1\",\"PortalGun\":[\"Jack\"]}",
            "{\"format\":\"wa-region-owners-v1\",\"ChickenChunks\":[],\"PortalGun\":[42]}",
            "{\"format\":\"wa-region-owners-v1\",\"ChickenChunks\":[],\"PortalGun\":[],\"PortalGun\":[]}")) {
            Files.write(snapshot.toPath(), bad.getBytes(StandardCharsets.UTF_8));
            pending();
            assertFalse(review.exists());
        }
    }

    @Test
    public void failedHqmLoadPausesJoinsWithoutCreatingEmptyReview() throws Exception {
        HqmLegacyNames.loaded(root.newFolder("other"), false, Collections.emptySet(), Collections.emptyList());
        pending();
        assertFalse(review.exists());
        HqmLegacyNames.loaded(world, true, Collections.emptySet(), Collections.emptyList());
        pending();
        assertFalse(review.exists());
        roster();
        assertEquals("Jack", open().reserve(first, ALPHA, "Jack").entry.name);
    }

    @Test
    public void unusualProviderNamesCanOnlyBeHeld() throws Exception {
        roster("A B", "A@B");
        pending();
        JsonObject report = readReview();
        report.addProperty("approved", true);
        JsonObject owner = legacy(report, 0);
        owner.addProperty("uuid", first.toString());
        owner.addProperty("provider", "Alpha");
        owner.addProperty("original", "Normal");
        approve(report);
        pending();
        owner.addProperty("uuid", "");
        owner.addProperty("provider", "");
        owner.addProperty("original", "");
        approve(report);
        assertEquals("A B_2", open().reserve(first, ALPHA, "A B").entry.name);
        assertEquals("A@B_2", open().reserve(second, BETA, "A@B").entry.name);
    }
}
