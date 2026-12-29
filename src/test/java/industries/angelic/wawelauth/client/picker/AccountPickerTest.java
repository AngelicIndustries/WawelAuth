package industries.angelic.wawelauth.client.picker;

import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.client.picker.AccountChoice.Candidate;
import industries.angelic.wawelauth.client.picker.AccountChoice.Source;
import industries.angelic.wawelauth.client.picker.AccountPicker.Effect;
import industries.angelic.wawelauth.client.picker.AccountPicker.Row;
import industries.angelic.wawelauth.client.picker.AccountPicker.Target;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;

public class AccountPickerTest {

    private final UUID profile = new UUID(12, 34);
    private final Row first = new Row(1, "Alpha", "Same", profile, "Alex", AccountStatus.VALID);
    private final Row second = new Row(2, "Beta", "Same", profile, "Alex", AccountStatus.EXPIRED);

    private AccountPicker open(Target target) {
        return new AccountPicker(target, -1, Arrays.asList(second, first));
    }

    private static Stream<Candidate> unexpectedScan() {
        throw new AssertionError("Unexpected account list read");
    }

    @Test
    public void bindingDefaultAndUnknownPingAvoidListReads() {
        Candidate preferred = new Candidate(2, false);
        AccountChoice bound = AccountChoice.resolve(1, true, preferred, AccountPickerTest::unexpectedScan);
        Assert.assertEquals(Source.BOUND, bound.source);
        Assert.assertEquals(1, bound.accountId);
        Assert.assertEquals(
            Source.DEFAULT,
            AccountChoice.resolve(-1, false, preferred, AccountPickerTest::unexpectedScan).source);
        Assert.assertEquals(
            Source.NONE,
            AccountChoice.resolve(-1, false, null, AccountPickerTest::unexpectedScan).source);
    }

    @Test
    public void onlyUsableMatchesCanWinButExpiredMatchesCanPrompt() {
        Candidate expired = new Candidate(1, true);
        Candidate usable = new Candidate(2, false);
        Assert.assertEquals(Source.NONE, AccountChoice.resolve(-1, true, null, Stream::empty).source);
        Assert.assertEquals(Source.ASK, AccountChoice.resolve(-1, true, expired, () -> Stream.of(expired)).source);
        AccountChoice only = AccountChoice.resolve(-1, true, expired, () -> Stream.of(expired, usable));
        Assert.assertEquals(Source.ONLY_MATCH, only.source);
        Assert.assertEquals(2, only.accountId);
        Assert.assertEquals(
            Source.ASK,
            AccountChoice.resolve(-1, true, null, () -> Stream.of(usable, new Candidate(3, false))).source);
    }

    @Test
    public void hostAcceptanceIncludesOtherPathsAndChildrenButNotSiblingsOrIpSuffixes() {
        AcceptedAccounts accepted = new AcceptedAccounts(
            null,
            Arrays.asList("https://auth.example.org/path", "https://0.0.1"),
            Collections.emptyList());
        Assert.assertTrue(accepted.accepts(null, "https://auth.example.org/other", null, null, null));
        Assert.assertTrue(accepted.accepts(null, null, "https://sub.auth.example.org", null, null));
        Assert.assertFalse(accepted.accepts(null, null, null, "https://other.example.org", null));
        Assert.assertFalse(accepted.accepts(null, null, null, "https://127.0.0.1", null));
    }

    @Test
    public void keysAndLegacyNamesAreTrimmedAndCaseInsensitive() {
        AcceptedAccounts accepted = new AcceptedAccounts(" ab ", Collections.emptyList(), Arrays.asList(" Beta "));
        Assert.assertTrue(accepted.accepts("AB", null, null, null, null));
        Assert.assertTrue(accepted.accepts(null, null, null, null, "beta"));
        Assert.assertFalse(new AcceptedAccounts(" ", Collections.emptyList(), Arrays.asList(" ")).known());
    }

    @Test
    public void sameNameAndUuidOnlyMarkTheCurrentServersLocalProvider() {
        Assert.assertTrue(first.isLocalTo("Alpha"));
        Assert.assertFalse(second.isLocalTo("Alpha"));
        Assert.assertFalse(first.isLocalTo("Beta"));
        Assert.assertTrue(second.isLocalTo("Beta"));
        Assert.assertFalse(first.isLocalTo(null));
        Assert.assertFalse(first.isLocalTo("Same"));
    }

    @Test
    public void identicalLabelsAndUuidsStillSelectDistinctRowsOnce() {
        AccountPicker picker = open(Target.JOIN);
        Assert.assertEquals(Arrays.asList(first, second), picker.rows);
        Assert.assertEquals(Effect.SAVE_AND_JOIN, picker.select(second, second, -1, false));
        Assert.assertEquals(Effect.IGNORE, picker.select(first, first, -1, false));
    }

    @Test
    public void staleOrReassignedRowsAndChangedBindingsReloadWithoutSaving() {
        Row reassigned = new Row(1, "Beta", "Same", profile, "Alex", AccountStatus.VALID);
        Row replaced = new Row(1, "Alpha", "Same", new UUID(1, 2), "Alex", AccountStatus.VALID);
        Assert.assertEquals(Effect.RELOAD, open(Target.JOIN).select(first, null, -1, false));
        Assert.assertEquals(Effect.RELOAD, open(Target.JOIN).select(first, reassigned, -1, false));
        Assert.assertEquals(Effect.RELOAD, open(Target.SERVER).select(first, replaced, -1, false));
        Assert.assertEquals(Effect.RELOAD, open(Target.WORLD).select(first, first, 2, false));
        Assert.assertEquals(Effect.IGNORE, open(Target.SERVER).select(reassigned, reassigned, -1, false));
    }

    @Test
    public void loginCanBindANewAccountButCannotTriggerAJoin() {
        AccountPicker picker = new AccountPicker(Target.JOIN, -1, Collections.emptyList());
        Assert.assertEquals(Effect.SAVE_AND_SHOW_BOUND, picker.select(first, first, -1, true));
        Assert.assertEquals(Effect.IGNORE, picker.select(first, first, -1, true));
        Assert.assertEquals(Effect.SAVE, open(Target.SERVER).select(first, first, -1, false));
    }

    @Test
    public void deferredJoinRechecksOwnershipAndCannotBeReplayedAfterReload() {
        Row reassigned = new Row(first.id, "Beta", "Same", profile, "Alex", AccountStatus.VALID);
        for (Row current : Arrays.asList(null, reassigned, first)) {
            AccountPicker picker = open(Target.JOIN);
            Assert.assertEquals(Effect.SAVE_AND_JOIN, picker.select(first, first, -1, false));
            long binding = current == first ? second.id : first.id;
            Runnable unexpected = () -> Assert.fail("Stale selection resumed");
            int[] reloads = { 0 };
            picker.resumeJoin(current, binding, () -> reloads[0]++, unexpected);
            picker.resumeJoin(first, first.id, unexpected, unexpected);
            Assert.assertEquals(1, reloads[0]);
        }
    }

    @Test
    public void onlyWorldPickersAcceptClear() {
        Assert.assertEquals(Effect.SAVE, open(Target.WORLD).select(null, null, -1, false));
        Assert.assertEquals(Effect.SAVE, open(Target.NEW_WORLD).select(null, null, -1, false));
        Assert.assertEquals(Effect.IGNORE, open(Target.JOIN).select(null, null, -1, false));
        Assert.assertEquals(Effect.IGNORE, open(Target.SERVER).select(null, null, -1, false));
    }

    @Test
    public void replacementAndCloseInvalidateOnlyTheirOwnRequests() {
        AccountPicker a = open(Target.JOIN);
        AccountPicker b = open(Target.SERVER);
        AccountPicker.Request old = a.beginRequest();
        AccountPicker.Request other = b.beginRequest();
        Assert.assertFalse(a.isCurrent(other));
        AccountPicker.Request latest = a.beginRequest();
        Assert.assertFalse(a.isCurrent(old));
        Assert.assertTrue(a.isCurrent(latest));
        a.cancel();
        Assert.assertFalse(a.isCurrent(latest));
        Assert.assertEquals(Effect.IGNORE, a.select(first, first, -1, true));
        Assert.assertTrue(b.isCurrent(other));
        Assert.assertEquals(Effect.SAVE, b.select(first, first, -1, false));
        Assert.assertFalse(b.isCurrent(other));
    }
}
