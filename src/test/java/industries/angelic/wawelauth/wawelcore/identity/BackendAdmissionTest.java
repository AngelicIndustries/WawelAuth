package industries.angelic.wawelauth.wawelcore.identity;

import java.util.Collections;
import java.util.UUID;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.wawelcore.identity.ServerNames.Entry;

public class BackendAdmissionTest {

    private final Object connection = new Object();
    private final UUID id = UUID.randomUUID();
    private int writes;
    private boolean unavailable;
    private final ServerNames names = new ServerNames(new ServerNames.Store() {

        @Override
        public Iterable<Entry> load() {
            return Collections.emptyList();
        }

        @Override
        public void save(Entry entry, boolean firstAdmission) {
            if (unavailable) throw new IllegalStateException("Store unavailable");
            writes++;
        }
    });
    private final ProxyRoster<Object> roster = ProxyRoster.guarded(names);

    private UUID begin() {
        roster.reserve(connection, id, "alpha", "Jack", "alpha");
        return roster.begin(connection, "first");
    }

    @Test
    public void inspectionIsBoundToOneAttemptAndCannotAdmit() {
        UUID attempt = begin();
        Assert.assertThrows(IllegalStateException.class, () -> roster.admit(attempt, "first", id, "Jack", true));
        Assert.assertThrows(IllegalStateException.class, () -> roster.inspect(attempt, "second", id, "Jack"));
        Assert.assertFalse(roster.inspect(attempt, "first", id, "Jack"));
        Assert.assertThrows(IllegalStateException.class, () -> roster.inspect(attempt, "first", id, "Jack"));
        Assert.assertThrows(IllegalStateException.class, () -> roster.connected(connection, "first", attempt));
        roster.cancel(connection, attempt);
        Assert.assertThrows(IllegalStateException.class, () -> roster.admit(attempt, "first", id, "Jack", true));
        Assert.assertEquals(0, writes);
    }

    @Test
    public void noVisibilityBeforeCommitAndSwitch() {
        UUID attempt = begin();
        Assert.assertThrows(IllegalStateException.class, () -> roster.connected(connection, "first"));
        Assert.assertThrows(IllegalStateException.class, () -> roster.connected(connection, "first", attempt));
        Assert.assertThrows(IllegalStateException.class, () -> roster.admit(attempt, "second", id, "Jack", true));
        Assert.assertThrows(
            IllegalStateException.class,
            () -> roster.admit(attempt, "first", UUID.randomUUID(), "Jack", true));
        Assert.assertThrows(IllegalStateException.class, () -> roster.admit(attempt, "first", id, "jack", true));
        Assert.assertNull(names.find(id));
        roster.inspect(attempt, "first", id, "Jack");
        roster.admit(attempt, "first", id, "Jack", false);
        Assert.assertEquals(1, writes);
        Assert.assertNull(roster.backendOf(connection));
        Assert.assertThrows(IllegalStateException.class, () -> roster.admit(attempt, "first", id, "Jack", true));
        Assert.assertThrows(IllegalStateException.class, () -> roster.connected(connection, "second", attempt));
        roster.connected(connection, "first", attempt);
        Assert.assertEquals("first", roster.backendOf(connection));
    }

    @Test
    public void cancelledAndSupersededTransfersKeepOldRoster() {
        UUID first = begin();
        roster.inspect(first, "first", id, "Jack");
        roster.admit(first, "first", id, "Jack", true);
        roster.connected(connection, "first", first);
        UUID old = roster.begin(connection, "second");
        UUID retry = roster.begin(connection, "second");
        roster.cancel(connection, old);
        Assert.assertThrows(IllegalStateException.class, () -> roster.admit(old, "second", id, "Jack", true));
        roster.inspect(retry, "second", id, "Jack");
        roster.admit(retry, "second", id, "Jack", true);
        roster.cancel(connection, retry);
        Assert.assertThrows(IllegalStateException.class, () -> roster.connected(connection, "second", retry));
        Assert.assertEquals("first", roster.backendOf(connection));
        UUID next = roster.begin(connection, "second");
        Assert.assertTrue(roster.inspect(next, "second", id, "Jack"));
        roster.admit(next, "second", id, "Jack", true);
        roster.connected(connection, "second", next);
        Assert.assertEquals(1, writes);
        Assert.assertEquals("second", roster.backendOf(connection));
    }

    @Test
    public void proxyNegotiationAppliesToOnlyOneClientConnection() {
        roster.reserve(new Object(), UUID.randomUUID(), "beta", "Jack", "beta");
        UUID first = begin();
        roster.assignedNamesSupported(connection);
        roster.inspect(first, "first", id, "Jack_2");
        roster.admit(first, "first", id, "Jack_2", false);
        roster.connected(connection, "first", first);
        roster.disconnect(connection);
        UUID second = begin();
        roster.inspect(second, "first", id, "Jack_2");
        Assert.assertThrows(IllegalStateException.class, () -> roster.admit(second, "first", id, "Jack_2", false));
    }

    @Test
    public void renamedPlayerNeedsSupportEvenOnReconnect() {
        roster.reserve(new Object(), UUID.randomUUID(), "beta", "Jack", "beta");
        UUID attempt = begin();
        Assert.assertFalse(roster.inspect(attempt, "first", id, "Jack_2"));
        Assert.assertThrows(IllegalStateException.class, () -> roster.admit(attempt, "first", id, "Jack_2", false));
        roster.disconnect(connection);
        Assert.assertEquals(0, writes);
        UUID retry = begin();
        roster.inspect(retry, "first", id, "Jack_2");
        roster.admit(retry, "first", id, "Jack_2", true);
        roster.connected(connection, "first", retry);
        UUID transfer = roster.begin(connection, "second");
        roster.inspect(transfer, "second", id, "Jack_2");
        roster.admit(transfer, "second", id, "Jack_2", false);
        roster.connected(connection, "second", transfer);
        roster.disconnect(connection);
        UUID next = begin();
        Assert.assertTrue(roster.inspect(next, "first", id, "Jack_2"));
        Assert.assertThrows(IllegalStateException.class, () -> roster.admit(next, "first", id, "Jack_2", false));
        Assert.assertEquals(1, writes);
    }

    @Test
    public void disconnectedBeforeApprovalLeavesNoOwnerAndLostAcknowledgementKeepsOwner() {
        UUID old = begin();
        roster.disconnect(connection);
        UUID retry = begin();
        Assert.assertThrows(IllegalStateException.class, () -> roster.admit(old, "first", id, "Jack", true));
        Assert.assertEquals(0, writes);
        roster.inspect(retry, "first", id, "Jack");
        roster.admit(retry, "first", id, "Jack", true);
        roster.disconnect(connection);
        Assert.assertEquals("alpha", names.find(id).issuer);
        UUID next = begin();
        Assert.assertThrows(IllegalStateException.class, () -> roster.connected(connection, "first", retry));
        Assert.assertTrue(roster.inspect(next, "first", id, "Jack"));
        roster.admit(next, "first", id, "Jack", true);
        roster.connected(connection, "first", next);
        Assert.assertEquals(1, writes);
    }

    @Test
    public void failedWriteIsNotAnApproval() {
        UUID attempt = begin();
        roster.inspect(attempt, "first", id, "Jack");
        unavailable = true;
        Assert.assertThrows(IllegalStateException.class, () -> roster.admit(attempt, "first", id, "Jack", true));
        Assert.assertThrows(IllegalStateException.class, () -> roster.connected(connection, "first", attempt));
        roster.disconnect(connection);
        Assert.assertNull(names.find(id));
        Assert.assertEquals(0, writes);
    }
}
