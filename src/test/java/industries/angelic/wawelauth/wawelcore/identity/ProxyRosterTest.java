package industries.angelic.wawelauth.wawelcore.identity;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.wawelcore.identity.ServerNames.Entry;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames.Reservation;

public class ProxyRosterTest {

    private static final String NORTH = "https://example.org/North/sessionserver";
    private static final String SOUTH = "https://example.org/South/sessionserver";
    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();
    private final Object alpha = new Object();
    private final Object beta = new Object();
    private int writes;
    private final ServerNames names = new ServerNames(new ServerNames.Store() {

        @Override
        public Iterable<Entry> load() {
            return Collections.emptyList();
        }

        @Override
        public void save(Entry entry, boolean firstAdmission) {
            writes++;
        }
    });

    private final ProxyRoster<Object> roster = new ProxyRoster<>(names);

    @Test
    public void racingLoginsKeepTheirOwnAssignmentsWhenTheOtherPlayerRetries() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CyclicBarrier start = new CyclicBarrier(2);
        try {
            Future<Entry> north = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return roster.reserve(alpha, first, "north", "Jack", NORTH);
            });
            Future<Entry> south = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return roster.reserve(beta, second, "south", "Jack", SOUTH);
            });
            Entry a = north.get(10, TimeUnit.SECONDS);
            Entry b = south.get(10, TimeUnit.SECONDS);
            Assert.assertEquals(
                new HashSet<>(Arrays.asList("Jack", "Jack_2")),
                new HashSet<>(Arrays.asList(a.name, b.name)));
            Assert.assertEquals(0, writes);
            roster.disconnect(alpha);
            Assert.assertEquals(a.name, roster.reserve(alpha, first, "north", "Jack", NORTH).name);
            Assert.assertSame(b, roster.connected(beta, "lobby"));
            Assert.assertEquals(first, roster.connected(alpha, "lobby").id);
            Assert.assertEquals(2, writes);
            Assert.assertEquals(first, names.find(a.name).id);
            Assert.assertEquals(second, names.find(b.name).id);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void cancelledAttemptCannotCloseItsReplacementBeforeOrAfterAttachment() {
        ProxyRoster<Object>.Pending old = roster.prepare(first, "north", "Jack", NORTH);
        old.close();
        ProxyRoster<Object>.Pending next = roster.prepare(first, "north", "Jack", NORTH);
        old.close();
        Assert.assertThrows(IllegalStateException.class, () -> roster.prepare(first, "north", "Jack", NORTH));
        next.attach(alpha, first, "Jack");
        old.close();
        Assert.assertEquals(first, roster.connected(alpha, "lobby").id);
        Assert.assertEquals(1, writes);
    }

    @Test
    public void assignedNameIsAvailableBeforeAPlayerExistsAndSurvivesReverseReconnect() {
        try (ProxyRoster<Object>.Pending a = roster.prepare(first, "north", "Jack", NORTH);
            ProxyRoster<Object>.Pending b = roster.prepare(second, "south", "Jack", SOUTH)) {
            Assert.assertEquals("Jack", a.entry().name);
            Assert.assertEquals("Jack_2", b.entry().name);
            b.attach(beta, second, "Jack_2");
            a.attach(alpha, first, "Jack");
            Assert.assertThrows(IllegalStateException.class, () -> b.attach(new Object(), second, "Jack_2"));
        }
        Assert.assertEquals(0, writes);
        roster.connected(alpha, "lobby");
        roster.connected(beta, "lobby");
        roster.disconnect(alpha);
        roster.disconnect(beta);
        Assert.assertEquals("Jack_2", roster.reserve(beta, second, "south", "Jack", SOUTH).name);
        Assert.assertEquals("Jack", roster.reserve(alpha, first, "north", "Jack", NORTH).name);
        roster.connected(beta, "game");
        roster.connected(alpha, "game");
        Assert.assertEquals(2, writes);
    }

    @Test
    public void cancelledOrMismatchedHandoffsReleaseOnlyThePendingReservation() {
        roster.reserve(alpha, first, "north", "Jack", NORTH);
        ProxyRoster<Object>.Pending cancelled = roster.prepare(second, "south", "Jack", SOUTH);
        cancelled.close();
        Assert.assertThrows(IllegalStateException.class, () -> cancelled.attach(beta, second, "Jack_2"));
        Assert.assertThrows(
            IllegalStateException.class,
            () -> roster.prepare(second, "south", "Jack", SOUTH)
                .attach(beta, first, "Jack_2"));
        Assert.assertThrows(
            IllegalStateException.class,
            () -> roster.prepare(second, "south", "Jack", SOUTH)
                .attach(beta, second, "Jack"));
        Assert.assertThrows(
            IllegalStateException.class,
            () -> roster.prepare(second, "south", "Jack", SOUTH)
                .attach(alpha, second, "Jack_2"));
        Assert.assertEquals("Jack_2", roster.reserve(beta, second, "south", "Jack", SOUTH).name);
        Assert.assertEquals(0, writes);
        Assert.assertEquals(first, roster.connected(alpha, "lobby").id);
    }

    @Test
    public void providerVisibilityFollowsTheBackendAndNamesFollowTheConnection() {
        Entry a = roster.reserve(alpha, first, "north", "Jack", NORTH);
        Entry b = roster.reserve(beta, second, "south", "jack", SOUTH);
        Assert.assertEquals("Jack", a.name);
        Assert.assertEquals("jack_2", b.name);
        Assert.assertNull(names.find(first));
        Assert.assertTrue(
            roster.providersFor(alpha)
                .isEmpty());
        Assert.assertSame(a, roster.connected(alpha, "lobby"));
        Assert.assertEquals(Collections.singletonMap(first, NORTH), roster.providersFor(alpha));
        Assert.assertSame(b, roster.connected(beta, "lobby"));
        Map<UUID, String> before = roster.providersFor(alpha);
        Assert.assertEquals(2, before.size());
        Assert.assertEquals(before, roster.providersFor(beta));

        Assert.assertSame(a, roster.connected(alpha, "game"));
        Assert.assertEquals(Collections.singletonMap(second, SOUTH), roster.providersFor(beta));
        Assert.assertEquals(Collections.singletonMap(first, NORTH), roster.providersFor(alpha));
        Assert.assertThrows(IllegalStateException.class, () -> names.reserve(first, "north", "Jack"));
        Assert.assertSame(a, roster.connected(alpha, "lobby"));
        Assert.assertEquals(before, roster.providersFor(alpha));
        Assert.assertEquals(2, writes);
        roster.disconnect(alpha);
        Assert.assertEquals(Collections.singletonMap(second, SOUTH), roster.providersFor(beta));
        Assert.assertTrue(
            roster.providersFor(alpha)
                .isEmpty());
        Assert.assertEquals("Jack", names.find(first).name);
    }

    @Test
    public void snapshotIncludesViewersWithoutProvidersAndExcludesPendingAndDepartedPlayers() {
        roster.reserve(alpha, first, "north", "Jack", NORTH);
        roster.reserve(beta, second, "south", "Bob", null);
        Assert.assertNull(roster.backendOf(beta));
        Assert.assertThrows(NullPointerException.class, () -> roster.snapshot(null));
        roster.connected(alpha, "lobby");
        Assert.assertEquals(Collections.singletonList(alpha), roster.snapshot("lobby").viewers);
        roster.connected(beta, "lobby");
        ProxyRoster.Snapshot<Object> before = roster.snapshot("lobby");
        Assert.assertEquals(2, before.viewers.size());
        Assert.assertEquals(Collections.singletonMap(first, NORTH), before.providers);
        roster.connected(alpha, "game");
        Assert.assertEquals("game", roster.backendOf(alpha));
        Assert.assertEquals(Collections.singletonList(beta), roster.snapshot("lobby").viewers);
        Assert.assertTrue(roster.snapshot("lobby").providers.isEmpty());
        roster.disconnect(beta);
        Assert.assertNull(roster.backendOf(beta));
        Assert.assertTrue(roster.snapshot("lobby").viewers.isEmpty());
        Assert.assertEquals(2, before.viewers.size());
        Assert.assertEquals(NORTH, before.providers.get(first));
        Assert.assertThrows(UnsupportedOperationException.class, before.viewers::clear);
        Assert.assertThrows(UnsupportedOperationException.class, before.providers::clear);
    }

    @Test
    public void cancelledLoginAndLateEventsCannotAffectAnEqualReplacementConnection() {
        // Some hosts compare connections by player UUID. Distinct sockets must stay distinct.
        Object old = new String("Jack");
        Object next = new String("Jack");
        roster.reserve(old, first, "north", "Jack", NORTH);
        roster.disconnect(old);
        Assert.assertEquals(0, writes);
        Assert.assertNull(names.find("Jack"));
        Assert.assertEquals("Jack", roster.reserve(next, first, "north", "Jack", NORTH).name);
        roster.connected(next, "world");
        roster.disconnect(old);
        Assert.assertThrows(IllegalStateException.class, () -> roster.connected(old, "lobby"));
        Assert.assertThrows(IllegalStateException.class, () -> roster.reserve(next, second, "south", "jack", SOUTH));
        Assert.assertEquals(Collections.singletonMap(first, NORTH), roster.providersFor(next));
        Assert.assertEquals(1, writes);
    }

    @Test
    public void failedAdmissionDoesNotExposeAPlayerOrKeepTheNameAfterDisconnect() {
        ProxyRoster<Object> proxy = new ProxyRoster<>(new ServerNames(new ServerNames.Store() {

            @Override
            public Iterable<Entry> load() {
                return Collections.emptyList();
            }

            @Override
            public void save(Entry entry, boolean firstAdmission) {
                throw new IllegalStateException("Store unavailable");
            }
        }));
        proxy.reserve(alpha, first, "north", "Jack", NORTH);
        Assert.assertThrows(IllegalStateException.class, () -> proxy.connected(alpha, "lobby"));
        Assert.assertTrue(
            proxy.providersFor(alpha)
                .isEmpty());
        proxy.disconnect(alpha);
        Assert.assertEquals("Jack", proxy.reserve(beta, second, "south", "Jack", SOUTH).name);
    }

    @Test
    public void staleCloseCannotReleaseAReconnectedPlayer() {
        Reservation previous = names.reserve(first, "north", "Jack");
        previous.admit();
        previous.close();
        Reservation current = names.reserve(first, "north", "Jack");
        current.admit();
        previous.close();
        Assert.assertThrows(IllegalStateException.class, () -> names.reserve(first, "north", "Jack"));
        current.close();
        Assert.assertThrows(IllegalStateException.class, () -> names.reserve(first, "south", "Jack"));
        Assert.assertEquals(1, writes);
    }
}
