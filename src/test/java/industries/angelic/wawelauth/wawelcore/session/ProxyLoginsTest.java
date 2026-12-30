package industries.angelic.wawelauth.wawelcore.session;

import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.wawelcore.identity.ProxyRoster;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames.Entry;
import industries.angelic.wawelauth.wawelcore.session.SessionVerifier.Verified;

public class ProxyLoginsTest {

    private final ServerNames names = new ServerNames(new ServerNames.Store() {

        @Override
        public Iterable<Entry> load() {
            return Collections.emptyList();
        }

        @Override
        public void save(Entry entry, boolean firstAdmission) {}
    });

    private long now;
    private final ProxyRoster<Object> roster = new ProxyRoster<>(names);
    private final ProxyLogins<Object> logins = new ProxyLogins<>(roster, () -> now, 10);
    private final Object alpha = new Object();
    private final Object beta = new Object();
    private final Verified a = verified("a");
    private final Verified b = verified("b");

    private static Verified verified(String serverId) {
        return verified(serverId, UUID.randomUUID());
    }

    private static Verified verified(String serverId, UUID id) {
        SessionVerifier verifier = new SessionVerifier(message -> {});
        return verifier.verify(
            "Jack",
            serverId,
            (name, hash) -> Collections.singletonMap("id", id.toString()),
            "https://" + serverId + ".test/sessionserver",
            Collections.emptyList());
    }

    @Test
    public void denialReleasesOnlyTheMatchingPendingLogin() {
        Assert.assertEquals("Jack", logins.prepare(a));
        Assert.assertEquals("Jack_2", logins.prepare(b));
        logins.discard("a");
        logins.discard("a");
        Assert.assertSame(b, logins.attach("b", beta, b.profile.id, "Jack_2"));
        logins.discard("b");
        Assert.assertThrows(IllegalStateException.class, () -> logins.prepare(b));
        Assert.assertEquals("Jack", logins.prepare(a));
    }

    @Test
    public void responseReferencesAreSingleUseAndSeparateFromServerIdLogins() {
        ProxyLogins.ReferencedProfile first = logins.prepareReferenced(a);
        ProxyLogins.ReferencedProfile second = logins.prepareReferenced(b);
        Assert.assertNotEquals(first.reference, second.reference);
        Assert.assertThrows(IllegalStateException.class, () -> logins.attach("a", alpha, a.profile.id, first.name));
        Assert.assertSame(b, logins.attachReferenced(second.reference, beta, b.profile.id, "Jack_2"));
        Assert.assertThrows(
            IllegalStateException.class,
            () -> logins.attachReferenced(second.reference, alpha, a.profile.id, first.name));
        Assert.assertSame(a, logins.attachReferenced(first.reference, alpha, a.profile.id, "Jack"));
    }

    @Test
    public void expiredReferenceCannotConsumeANewReservationForTheSameProfile() {
        UUID old = logins.prepareReferenced(a).reference;
        now = 10;
        ProxyLogins.ReferencedProfile next = logins.prepareReferenced(a);
        Assert
            .assertThrows(IllegalStateException.class, () -> logins.attachReferenced(old, beta, a.profile.id, "Jack"));
        Assert.assertSame(a, logins.attachReferenced(next.reference, alpha, a.profile.id, "Jack"));
    }

    @Test
    public void sameNameInReverseLoginOrderKeepsBothProfilesAndProviders() {
        Assert.assertEquals("Jack", logins.prepare(a));
        Assert.assertEquals("Jack_2", logins.prepare(b));
        Assert.assertSame(b, logins.attach("b", beta, b.profile.id, "Jack_2"));
        Assert.assertSame(a, logins.attach("a", alpha, a.profile.id, "Jack"));
        Assert.assertNull(names.find("Jack"));
        Assert.assertEquals("Jack_2", roster.connected(beta, "game").name);
        Assert.assertEquals("Jack", roster.connected(alpha, "game").name);
        Assert.assertEquals(
            a.sessionUrl,
            roster.providersFor(beta)
                .get(a.profile.id));
        Assert.assertEquals(
            b.sessionUrl,
            roster.providersFor(alpha)
                .get(b.profile.id));
    }

    @Test
    public void duplicateMissingAndUnknownAttemptsCannotTakeOverTheOriginal() {
        Assert.assertThrows(IllegalStateException.class, () -> logins.prepare(verified("")));
        Assert.assertThrows(IllegalStateException.class, () -> logins.prepare(null));
        logins.prepare(a);
        Assert.assertThrows(IllegalStateException.class, () -> logins.prepare(verified("a", b.profile.id)));
        Assert.assertThrows(IllegalStateException.class, () -> logins.attach(null, beta, a.profile.id, "Jack"));
        Assert.assertThrows(IllegalStateException.class, () -> logins.attach("b", beta, a.profile.id, "Jack"));
        Assert.assertSame(a, logins.attach("a", alpha, a.profile.id, "Jack"));
        Assert.assertThrows(IllegalStateException.class, () -> logins.attach("a", beta, a.profile.id, "Jack"));
        Assert.assertEquals("Jack_2", logins.prepare(b));
    }

    @Test
    public void wrongProfileConsumesAndReleasesOnlyThatAttempt() {
        logins.prepare(a);
        logins.prepare(b);
        Assert.assertThrows(IllegalStateException.class, () -> logins.attach("a", alpha, b.profile.id, "Jack"));
        Assert.assertThrows(IllegalStateException.class, () -> logins.attach("a", alpha, a.profile.id, "Jack"));
        Assert.assertEquals("Jack", logins.prepare(verified("retry", a.profile.id)));
        Assert.assertThrows(IllegalStateException.class, () -> logins.attach("retry", alpha, a.profile.id, "jack"));
        Verified next = verified("next", a.profile.id);
        Assert.assertEquals("Jack", logins.prepare(next));
        Assert.assertSame(b, logins.attach("b", beta, b.profile.id, "Jack_2"));
    }

    @Test
    public void exactExpiryAppliesEvenBeforeTheScheduledSweepAndAcrossClockWrap() {
        now = Long.MAX_VALUE - 5;
        logins.prepare(a);
        now++;
        logins.prepare(b);
        now += 9;
        Assert.assertThrows(IllegalStateException.class, () -> logins.attach("a", alpha, a.profile.id, "Jack"));
        Assert.assertSame(b, logins.attach("b", beta, b.profile.id, "Jack_2"));
        Assert.assertEquals("Jack", logins.prepare(verified("retry", a.profile.id)));
        now += 10;
        Verified next = verified("next", a.profile.id);
        Assert.assertEquals("Jack", logins.prepare(next));
        Assert.assertThrows(IllegalStateException.class, () -> logins.attach("retry", alpha, a.profile.id, "Jack"));
        Assert.assertSame(next, logins.attach("next", alpha, a.profile.id, "Jack"));
    }

    @Test
    public void sweepAndShutdownReleasePendingReservationsAndLeaveAttachedPlayersAlone() {
        logins.prepare(a);
        now += 10;
        Assert.assertEquals(1, logins.expire());
        Assert.assertEquals(0, logins.expire());
        Assert.assertEquals("Jack", roster.reserve(alpha, a.profile.id, a.issuer, "Jack", a.sessionUrl).name);
        logins.prepare(b);
        logins.close();
        logins.close();
        Assert.assertThrows(IllegalStateException.class, () -> logins.prepare(b));
        Assert.assertThrows(IllegalStateException.class, () -> logins.attach("b", beta, b.profile.id, "Jack_2"));
        Assert.assertEquals("Jack_2", roster.reserve(beta, b.profile.id, b.issuer, "Jack", b.sessionUrl).name);
        Assert.assertEquals("Jack", roster.connected(alpha, "game").name);
    }

    @Test
    public void onlyOneConcurrentLoginCanClaimTheAttempt() throws Exception {
        logins.prepare(a);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CyclicBarrier start = new CyclicBarrier(2);
        try {
            Future<Boolean> first = pool.submit(() -> claim(start, alpha));
            Future<Boolean> second = pool.submit(() -> claim(start, beta));
            Assert.assertNotEquals(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    private boolean claim(CyclicBarrier start, Object player) throws Exception {
        start.await(5, TimeUnit.SECONDS);
        try {
            Assert.assertSame(a, logins.attach("a", player, a.profile.id, "Jack"));
            return true;
        } catch (IllegalStateException denied) {
            return false;
        }
    }
}
