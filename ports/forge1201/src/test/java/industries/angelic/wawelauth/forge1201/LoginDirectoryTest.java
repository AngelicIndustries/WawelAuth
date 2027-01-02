package industries.angelic.wawelauth.forge1201;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.data.ProviderAwareUserListType;
import industries.angelic.wawelauth.wawelcore.data.UuidUtil;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class LoginDirectoryTest {
    private static final String ISSUER = "https://example.org/sessionserver";
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();
    private Path world, config, names;

    @Before
    public void setup() throws IOException {
        world = temporary.newFolder("world").toPath();
        names = world.resolve("data/wawelauth-names.json");
        config = temporary.getRoot().toPath().resolve("fallback-servers.json");
    }

    private void configure(String... urls) throws IOException {
        var entries = new java.util.StringJoiner(",");
        for (String url : urls) entries.add("{\"sessionServerUrl\":\"" + url + "\"}");
        Files.writeString(config, "{\"fallbackServers\":[" + entries + "]}");
    }

    @Test
    public void commandsUseCommittedServerNamesAcrossRestarts() throws IOException {
        configure(ISSUER, "https://second.example/sessionserver");
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        Files.createDirectories(names.getParent());
        var directory = new ServerNames(new WorldNames(names));
        try (var original = directory.reserve(first, ISSUER, "Jack");
             var duplicate = directory.reserve(second, "https://second.example/sessionserver", "Jack")) {
            original.admit();
            duplicate.admit();
        }
        directory.logout(first);
        try (var renamed = directory.reserve(first, ISSUER, "NewName")) {
            renamed.admit();
        }
        try (var live = LoginDirectory.open(config, world, true, "test")) {
            assertEquals(new GameProfile(first, "Jack"), live.assignedProfile("jack"));
            assertEquals(new GameProfile(second, "Jack_2"), live.assignedProfile("JACK_2"));
            assertNull(live.assignedProfile("NewName"));
            assertNull(live.assignedProfile("Missing"));
        }
    }

    @Test
    public void lanRequiresExplicitOfflineOptInAndNeverAdmitsVanillaFallbackProfiles() throws IOException {
        var owner = new GameProfile(UUID.randomUUID(), "Host");
        var fallback = new GameProfile(UuidUtil.offlinePlayerUuid("Guest"), "Guest");
        try (var strict = LoginDirectory.lan(world, owner, null, List.of(), false)) {
            assertNull(strict.verify("Guest", "fixture", null));
            assertThrows(IllegalStateException.class, () -> strict.reserve(fallback));
        }
        try (var open = LoginDirectory.lan(world, owner, null, List.of(), true)) {
            assertThrows(IllegalStateException.class, () -> open.reserve(fallback));
            var guest = open.verify("Guest", "fixture", null);
            assertEquals(fallback.getId(), guest.getId());
            try (var reservation = open.reserve(guest)) {
                reservation.admit();
            }
        }
        var saved = new ServerNames(new WorldNames(world.resolve("wawelauth/lan-names.json")));
        assertEquals("offline", saved.find(fallback.getId()).issuer);
        assertNull(saved.find(owner.getId()));
        assertFalse(Files.exists(names));
    }

    @Test
    public void liveLanEditsKeepOwnershipButRequireARecheckForPendingJoins() throws IOException {
        var owner = new GameProfile(UUID.randomUUID(), "Host");
        try (var live = LoginDirectory.lan(world, owner, null, List.of(), true)) {
            var pending = live.verify("Pending", "fixture", null);
            var guest = live.verify("Guest", "fixture", null);
            try (var reservation = live.reserve(guest)) {
                reservation.admit();
                live.updateLanAccess(List.of(), false);
                assertNull(live.verify("Other", "fixture", null));
                assertThrows(IllegalStateException.class, () -> live.reserve(pending));
                var invalid = new FallbackServer();
                invalid.setSessionServerUrl("http://example.org/sessionserver");
                assertThrows(IOException.class, () -> live.updateLanAccess(List.of(invalid), true));
                assertNull(live.verify("Other", "fixture", null));
            }
            live.updateLanAccess(List.of(), true);
            try (var again = live.reserve(live.verify("Guest", "fixture", null))) {
                assertEquals("Guest", again.entry.name);
            }
        }
    }

    @Test
    public void lanProtectsHostNameAndIdAndUnclaimedPlayerData() throws IOException {
        var owner = new GameProfile(UuidUtil.offlinePlayerUuid("SameId"), "Host");
        Files.createFile(Files.createDirectory(world.resolve("playerdata"))
            .resolve(UuidUtil.offlinePlayerUuid("Existing") + ".dat"));
        try (var open = LoginDirectory.lan(world, owner, null, List.of(), true)) {
            for (String name : List.of("HOST", "SameId", "Existing")) {
                var guest = open.verify(name, "fixture", null);
                assertThrows(IllegalStateException.class, () -> open.reserve(guest));
            }
        }
    }

    @Test
    public void optInIsRequiredAndManagedWorldRequiresConfiguration() throws IOException {
        assertNull(LoginDirectory.open(config, world, true, "test"));
        assertFalse(Files.exists(names));
        configure(ISSUER);
        assertThrows(IOException.class, () -> LoginDirectory.open(config, world, false, "test"));
        assertFalse(Files.exists(names));
        assertNotNull(LoginDirectory.open(config, world, true, "test"));
        Files.delete(config);
        assertThrows(IOException.class, () -> LoginDirectory.open(config, world, true, "test"));
    }

    @Test
    public void localHostRequiresExplicitOptInAndAValidOriginBeforeWritingState() throws IOException {
        Path settings = config.resolveSibling("server.json");
        Files.writeString(settings, "{}");
        assertNull(LoginDirectory.open(config, world, true, "test"));
        Files.writeString(settings, "{\"wawelAuthEnabled\":true,\"enableLocalAuth\":false}");
        assertNull(LoginDirectory.open(config, world, true, "test"));
        String enable = "{\"wawelAuthEnabled\":true,\"publicBaseUrl\":\"https://example.org\"";
        for (String invalid : new String[]{
                "{\"wawelAuthEnabled\":true}",
                "{\"wawelAuthEnabled\":true,\"publicBaseUrl\":\"http://example.org\"}",
                enable + ",\"apiRoot\":\"https://example.org/auth\"}",
                enable + ",\"registration\":{\"policy\":\"INVALID\"}}",
                enable + ",\"http\":{\"httpsEnabled\":false}}"
        }) {
            Files.writeString(settings, invalid);
            assertThrows(IOException.class, () -> LoginDirectory.open(config, world, true, "test"));
        }
        Files.writeString(settings, enable + "}");
        assertThrows(IOException.class, () -> LoginDirectory.open(config, world, false, "test"));
        configure("https://example.org/auth/sessionserver/");
        assertThrows(IOException.class, () -> LoginDirectory.open(config, world, true, "test"));
        assertFalse(Files.exists(names));
        assertFalse(Files.exists(config.resolveSibling("data")));
    }

    @Test
    public void webFeaturesRequireExplicitOptIn() throws IOException {
        Path file = config.resolveSibling("server.json");
        String base = "{\"wawelAuthEnabled\":true,\"publicBaseUrl\":\"https://example.org\"";
        for (String suffix : List.of("}", ",\"admin\":{}}", ",\"admin\":{\"enabled\":null},\"enablePublicPage\":null}")) {
            Files.writeString(file, base + suffix);
            var settings = LocalHost.settings(file);
            assertFalse(settings.getAdmin().isEnabled());
            assertFalse(settings.isPublicPageEnabled());
            assertFalse(settings.isPublicInfoApiEnabled());
        }
        Files.writeString(file, base + ",\"enablePublicInfoApi\":true,\"admin\":{\"enabled\":true}}");
        var enabled = LocalHost.settings(file);
        assertTrue(enabled.getAdmin().isEnabled());
        assertTrue(enabled.isPublicInfoApiEnabled());
        assertFalse(enabled.isPublicPageEnabled());
    }

    @Test
    public void invalidOrAmbiguousProvidersFailBeforeCreatingTheDirectory() throws IOException {
        configure();
        assertThrows(IOException.class, () -> LoginDirectory.open(config, world, true, "test"));
        for (String url : new String[]{"", "http://example.org", ISSUER + "?test", ISSUER + "#test"}) {
            configure(url);
            assertThrows(IOException.class, () -> LoginDirectory.open(config, world, true, "test"));
        }
        configure(ISSUER, "EXAMPLE.ORG/sessionserver/");
        assertThrows(IOException.class, () -> LoginDirectory.open(config, world, true, "test"));
        assertFalse(Files.exists(names));
    }

    @Test
    public void unclaimedPlayerDataBlocksBothInitialSetupAndIncompleteRestores() throws IOException {
        configure(ISSUER);
        UUID id = UUID.randomUUID();
        Files.createFile(Files.createDirectory(world.resolve("playerdata")).resolve(id + ".dat"));
        assertThrows(IOException.class, () -> LoginDirectory.open(config, world, true, "test"));
        assertFalse(Files.exists(names));
        Files.createDirectories(names.getParent());
        Files.writeString(names, "[]");
        assertThrows(IOException.class, () -> LoginDirectory.open(config, world, true, "test"));
        var directory = new ServerNames(new WorldNames(names));
        try (var reservation = directory.reserve(id, ISSUER, "Alex")) {
            reservation.admit();
        }
        assertNotNull(LoginDirectory.open(config, world, true, "test"));
        var reloaded = new ServerNames(new WorldNames(names));
        assertEquals(id, reloaded.find("alex").id);
        assertThrows(IllegalStateException.class, () -> reloaded.reserve(id, "https://other.example", "Alex"));
    }

    @Test
    public void providerRecordForABanDoesNotApproveUnreviewedOps() throws IOException {
        configure(ISSUER);
        var id = UUID.randomUUID();
        var row = "[{\"uuid\":\"" + id + "\",\"name\":\"Player\"}]";
        Files.writeString(config.resolveSibling("banned-players.json"), row);
        try (var access = AccessBindings.open(config.getParent())) {
            access.bind(ProviderAwareUserListType.BANS, id, ISSUER);
        }
        try (var active = LoginDirectory.open(config, world, true, "test")) {
            assertNull(active.owner(id));
        }
        Files.writeString(config.resolveSibling("ops.json"), row);
        assertThrows(IOException.class, () -> LoginDirectory.open(config, world, true, "test"));
        assertTrue(Files.readString(world.resolve(WorldReview.PATH)).contains(id.toString()));
    }

    @Test
    public void reviewUsesSavedUuidsAndPreservesDraftsOnConflicts() throws IOException {
        configure(ISSUER);
        UUID player = UUID.randomUUID(), admin = UUID.randomUUID(), cached = UUID.randomUUID();
        Files.createFile(Files.createDirectories(world.resolve("stats")).resolve(player + ".json"));
        Path ops = config.resolveSibling("ops.json");
        Files.writeString(ops, "[{\"name\":\"Admin\",\"uuid\":\"" + admin + "\"}]");
        Files.writeString(config.resolveSibling("usercache.json"),
            "[{\"name\":\"Hint\",\"uuid\":\"" + player + "\"},{\"name\":\"Lookup\",\"uuid\":\"" + cached + "\"}]");
        Path review = world.resolve(WorldReview.PATH);
        assertThrows(IOException.class, () -> LoginDirectory.open(config, world, true, "test"));
        var plan = JsonParser.parseString(Files.readString(review)).getAsJsonObject();
        var rows = plan.getAsJsonArray("players");
        assertEquals(2, rows.size());
        var provider = plan.getAsJsonObject("providers").keySet().iterator().next();
        for (var item : rows) {
            var row = item.getAsJsonObject();
            assertEquals("", row.get("provider").getAsString());
            assertEquals(player.toString().equals(row.get("uuid").getAsString()) ? "Hint" : "Admin",
                row.get("original").getAsString());
            row.addProperty("provider", provider);
            row.addProperty("name", "Alex");
        }
        plan.addProperty("approved", true);
        Files.writeString(review, plan.toString());
        assertThrows(IOException.class, () -> LoginDirectory.open(config, world, true, "test"));
        assertFalse(Files.exists(names));
        assertEquals(plan.toString(), Files.readString(review));
        rows.get(0).getAsJsonObject().addProperty("name", "Alex_2");
        Files.writeString(review, plan.toString());
        configure("https://changed.example/sessionserver");
        assertThrows(IOException.class, () -> LoginDirectory.open(config, world, true, "test"));
        assertFalse(Files.exists(names));
        configure(ISSUER);
        try (var opened = LoginDirectory.open(config, world, true, "test")) {
            assertNotNull(opened);
            assertFalse(Files.exists(review));
            var directory = new ServerNames(new WorldNames(names));
            assertEquals(ISSUER, directory.find(admin).issuer);
            assertEquals("Hint", directory.find(player).original);
            assertNull(directory.find(cached));
        }
    }

    @Test
    public void suffixSurvivesReloadAndAProviderRename() throws IOException {
        var store = new WorldNames(names);
        store.initialize();
        var directory = new ServerNames(store);
        UUID second = UUID.randomUUID();
        try (var owner = directory.reserve(UUID.randomUUID(), ISSUER, "LongPlayerName01");
             var other = directory.reserve(second, "another", "longplayername01")) {
            owner.admit();
            other.admit();
            assertEquals("longplayername_2", other.entry.name);
        }
        var reloaded = new ServerNames(new WorldNames(names));
        try (var returning = reloaded.reserve(second, "another", "NewName")) {
            assertEquals("longplayername_2", returning.entry.name);
            returning.admit();
        }
        var saved = new ServerNames(new WorldNames(names)).find(second);
        assertEquals("NewName", saved.original);
        assertEquals("longplayername_2", saved.name);
    }

    @Test
    public void incompleteAndDuplicateEntriesStopStartup() throws IOException {
        configure(ISSUER);
        Files.createDirectories(names.getParent());
        String row = "{\"id\":\"" + UUID.randomUUID() + "\",\"issuer\":\"" + ISSUER
            + "\",\"original\":\"Alex\",\"name\":\"Alex\"}";
        for (String stored : new String[]{"", "[{}]", "[" + row + "," + row + "]"}) {
            Files.writeString(names, stored);
            assertThrows(IOException.class, () -> LoginDirectory.open(config, world, true, "test"));
            assertEquals(stored, Files.readString(names));
        }
    }
}
