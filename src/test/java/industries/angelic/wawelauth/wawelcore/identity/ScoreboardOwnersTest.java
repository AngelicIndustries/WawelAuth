package industries.angelic.wawelauth.wawelcore.identity;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.wawelcore.identity.ServerNames.Entry;

public class ScoreboardOwnersTest {

    private final UUID a = UUID.randomUUID();
    private final UUID b = UUID.randomUUID();
    private final ScoreboardOwners board = new ScoreboardOwners(new HashSet<>(Arrays.asList("Alex", "Alex_2", "Fake")));

    @Test
    public void swapsUseOriginalNamesAndVerifiedIssuers() {
        board.record("Alex", a, "local");
        board.record("Alex_2", b, "other");
        Map<String, String> moves = board.moves(
            id -> a.equals(id) ? new Entry(a, "local", "NewName", "Alex_2") : new Entry(b, "other", "Alex", "Alex"));
        Assert.assertEquals(2, moves.size());
        Assert.assertEquals("Alex_2", moves.get("Alex"));
        Assert.assertEquals("Alex", moves.get("Alex_2"));
    }

    @Test
    public void rejectsMissingOrReassignedOwnersAndUnownedDestinations() {
        board.record("Alex", a, "local");
        Assert.assertThrows(IllegalArgumentException.class, () -> board.moves(id -> null));
        Assert.assertThrows(
            IllegalArgumentException.class,
            () -> board.moves(id -> new Entry(b, "local", "Alex", "New")));
        Assert.assertThrows(
            IllegalArgumentException.class,
            () -> board.moves(id -> new Entry(id, "other", "Alex", "Alex")));
        Assert.assertThrows(
            IllegalArgumentException.class,
            () -> board.moves(id -> new Entry(id, "local", "Alex", "Fake")));
        Assert.assertTrue(
            board.moves(id -> new Entry(id, "local", "Different", "Alex"))
                .isEmpty());
    }

    @Test
    public void reviewCannotGiveAnUnownedRowToAPlayerWithNoPriorScore() {
        Assert.assertThrows(
            IllegalArgumentException.class,
            () -> board.checkDestination(new Entry(a, "local", "New", "Fake")));
        board.checkDestination(new Entry(a, "local", "New", "Free"));
    }

    @Test
    public void noGuessingFromNamesOrDuplicateRecords() {
        Assert.assertTrue(
            board.moves(id -> { throw new AssertionError(); })
                .isEmpty());
        board.record("Alex", a, "local");
        Assert.assertThrows(IllegalArgumentException.class, () -> board.record("Alex", b, "other"));
        Assert.assertThrows(IllegalArgumentException.class, () -> board.record("Alex_2", a, "local"));
        Assert.assertThrows(IllegalArgumentException.class, () -> board.record("Gone", b, "other"));
    }
}
