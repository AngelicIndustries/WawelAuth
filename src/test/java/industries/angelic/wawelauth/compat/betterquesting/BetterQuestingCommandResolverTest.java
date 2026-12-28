package industries.angelic.wawelauth.compat.betterquesting;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.UUID;
import java.util.function.Function;

import org.junit.Test;

import com.mojang.authlib.GameProfile;

public class BetterQuestingCommandResolverTest {

    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();
    private final Function<String, GameProfile> directory = name -> "Jack_2".equalsIgnoreCase(name)
        ? new GameProfile(second, "Jack_2")
        : null;

    @Test
    public void assignedNamesOverrideTheQuestCacheForInvitesAndKicks() {
        assertEquals(
            second,
            BetterQuestingCommandResolver.cachedPlayer("Jack_2", true, directory, null)
                .getId());
        GameProfile member = BetterQuestingCommandResolver.cachedPlayer("JACK_2", true, directory, key -> first);
        assertEquals(second, member.getId());
        assertEquals("Jack_2", member.getName());
        assertNull(BetterQuestingCommandResolver.cachedPlayer("OldName", true, directory, key -> first));
    }

    @Test
    public void legacyOfflineNamesAreOnlyUsableForExistingMembers() {
        assertNull(BetterQuestingCommandResolver.cachedPlayer("Jack_2", false, directory, null));
        assertEquals(
            first,
            BetterQuestingCommandResolver.cachedPlayer("Jack_2", false, directory, key -> first)
                .getId());
    }

    @Test
    public void explicitIdsBypassTheNameDirectory() {
        String request = " " + second + " ";
        assertEquals(second, BetterQuestingCommandResolver.resolvePartyActionPlayerId(request));
        assertEquals(second, BetterQuestingCommandResolver.resolvePartyMemberActionPlayerId(request));
        assertEquals(second, BetterQuestingCommandResolver.resolvePlayerId(null, request));
    }
}
