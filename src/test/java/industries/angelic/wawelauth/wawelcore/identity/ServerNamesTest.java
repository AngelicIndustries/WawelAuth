package industries.angelic.wawelauth.wawelcore.identity;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import industries.angelic.wawelauth.wawelcore.identity.ServerNames.Reservation;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteServerNames;

public class ServerNamesTest {

    @Rule
    public final TemporaryFolder directory = new TemporaryFolder();
    private final UUID jack = UUID.randomUUID();
    private SqliteDatabase db;
    private ServerNames names;

    @Before
    public void open() {
        db = new SqliteDatabase(new java.io.File(directory.getRoot(), "names.db"));
        db.initialize();
        names = new ServerNames(new SqliteServerNames(db));
    }

    @After
    public void close() {
        db.close();
    }

    @Test
    public void differentIssuersKeepNamesAcrossRestartAndRename() {
        UUID other = UUID.randomUUID();
        names.reserve(jack, "local", "Jack")
            .admit();
        names.reserve(other, "Zeta", "jack")
            .admit();
        Assert.assertEquals(other, names.find("JACK_2").id);
        db.close();
        open();
        names.reserve(other, "Zeta", "NewName")
            .admit();
        names.reserve(jack, "local", "JACK")
            .admit();
        Assert.assertEquals("Jack", names.find(jack).name);
        Assert.assertEquals("jack_2", names.find(other).name);
        Assert.assertNull(names.find("NewName"));
        Assert.assertEquals("NewName", new ServerNames(new SqliteServerNames(db)).find(other).original);
    }

    @Test
    public void proxyRestartKeepsAssignmentsButForgetsLiveConnections() {
        ProxyRoster<Object> proxy = new ProxyRoster<>(names);
        Object a = new Object();
        Object b = new Object();
        UUID other = UUID.randomUUID();
        proxy.reserve(a, jack, "local", "Jack", null);
        proxy.connected(a, "lobby");
        proxy.reserve(b, other, "south", "Jack", "https://example.org/sessionserver");
        proxy.connected(b, "lobby");
        proxy.connected(b, "game");
        db.close();
        open();

        ProxyRoster<Object> restarted = new ProxyRoster<>(names);
        Assert.assertTrue(
            restarted.providersFor(b)
                .isEmpty());
        Object retry = new Object();
        restarted.reserve(retry, other, "south", "Renamed", "https://example.org/sessionserver");
        Assert.assertEquals("Jack_2", restarted.connected(retry, "game").name);
        Assert.assertEquals(jack, names.find("Jack").id);
        Assert.assertEquals("Renamed", names.find(other).original);
    }

    @Test
    public void rejectedLoginAndStaleCloseCannotReserveOrReleaseAnotherName() {
        Reservation veto = names.reserve(jack, "local", "Jack");
        Assert.assertNull(names.find("Jack"));
        veto.cancel();
        Reservation retry = names.reserve(jack, "local", "Jack");
        veto.cancel();
        Assert.assertThrows(IllegalStateException.class, veto::admit);
        retry.admit();
        retry.cancel();
        Assert.assertEquals("Jack", names.find(jack).name);
        Assert.assertThrows(IllegalStateException.class, retry::admit);
        Assert.assertThrows(IllegalStateException.class, () -> names.reserve(jack, "local", "Jack"));
        names.logout(jack);
        Assert.assertThrows(IllegalStateException.class, () -> names.reserve(jack, "Zeta", "Other"));
        Assert.assertEquals("Jack", names.reserve(jack, "local", "Other").entry.name);
    }

    @Test
    public void suffixesSkipLiteralClaimsAndFitTheWire() {
        names.reserve(jack, "other", "LongPlayerName_2")
            .admit();
        for (int i = 1; i < 11; i++) {
            names.reserve(UUID.randomUUID(), "source" + i, "LongPlayerNameAB")
                .admit();
        }
        Assert.assertEquals(jack, names.find("longplayername_2").id);
        Assert.assertEquals("LongPlayerNameAB", names.find("LongPlayerName_3").original);
        Assert.assertEquals("LongPlayerNameAB", names.find("LongPlayerNam_10").original);
    }

    @Test
    public void failedWriteDoesNotPublishOrReplaceAnAssignment() {
        ServerNames stale = new ServerNames(new SqliteServerNames(db));
        names.reserve(jack, "local", "Jack")
            .admit();
        Reservation collision = stale.reserve(UUID.randomUUID(), "other", "Jack");
        Assert.assertThrows(RuntimeException.class, collision::admit);
        Assert.assertNull(stale.find("Jack"));
        collision.cancel();
        Assert.assertEquals(jack, new ServerNames(new SqliteServerNames(db)).find("Jack").id);
    }

    @Test
    public void simultaneousCaseVariantsAndShortenedNamesDoNotCollide() {
        Reservation first = names.reserve(jack, "local", "Jack");
        Reservation second = names.reserve(UUID.randomUUID(), "Zeta", "JACK");
        Assert.assertEquals("JACK_2", second.entry.name);
        Assert.assertNull(names.find("JACK_2"));
        second.admit();
        first.cancel();
        Assert.assertEquals("Jack", names.reserve(UUID.randomUUID(), "third", "Jack").entry.name);
        Assert.assertEquals(
            "0123456789ABCDEF",
            names.reserve(UUID.randomUUID(), "other", "0123456789ABCDEFG").entry.name);
    }

    @Test
    public void concurrentReservationsAreDistinctBeforeAdmission() {
        java.util.List<CompletableFuture<Reservation>> attempts = IntStream.range(0, 16)
            .mapToObj(i -> CompletableFuture.supplyAsync(() -> names.reserve(UUID.randomUUID(), "source" + i, "Jack")))
            .collect(Collectors.toList());
        Set<String> taken = new HashSet<>();
        for (CompletableFuture<Reservation> attempt : attempts) {
            Reservation reservation = attempt.join();
            Assert.assertTrue(taken.add(reservation.entry.name));
            reservation.admit();
        }
        Assert.assertTrue(taken.contains("Jack"));
        Assert.assertTrue(taken.contains("Jack_16"));
    }
}
