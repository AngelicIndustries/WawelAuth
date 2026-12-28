package industries.angelic.wawelauth.wawelserver;

import java.util.concurrent.atomic.AtomicInteger;

import net.minecraft.command.PlayerNotFoundException;

import org.junit.Assert;
import org.junit.Test;

public class ProviderQualifiedPlayerLookupTest {

    @Test
    public void plainNamesAndSelectorsKeepTheOriginalLookup() {
        for (String name : new String[] { "WaTwin", "WaTwin_2", "@p", "@a[name=WaTwin_2]", "WaTwin@", "", null }) {
            AtomicInteger calls = new AtomicInteger();
            Assert.assertNull(ProviderQualifiedPlayerLookup.commandTarget(name, () -> {
                calls.incrementAndGet();
                return null;
            }));
            Assert.assertEquals(1, calls.get());
        }
    }

    @Test
    public void nativeErrorsReachTheCallerUnchanged() {
        PlayerNotFoundException missing = new PlayerNotFoundException();
        PlayerNotFoundException actual = Assert.assertThrows(
            PlayerNotFoundException.class,
            () -> ProviderQualifiedPlayerLookup.commandTarget("WaTwin", () -> { throw missing; }));
        Assert.assertSame(missing, actual);
    }

    @Test
    public void qualifiedMissStopsRequiredLookupButOptionalLookupReturnsNull() {
        for (String input : new String[] { "WaTwin@local", "WaTwin@Missing.Provider" }) {
            Assert.assertNull(ProviderQualifiedPlayerLookup.resolveOnlinePlayer(input));
            PlayerNotFoundException missing = Assert.assertThrows(
                PlayerNotFoundException.class,
                () -> ProviderQualifiedPlayerLookup.commandTarget(
                    input,
                    () -> { throw new AssertionError("qualified name reached the native lookup"); }));
            Assert.assertEquals("wawelauth.commands.online_player_not_found", missing.getMessage());
            Assert.assertArrayEquals(new Object[] { input }, missing.getErrorOjbects());
        }
    }
}
