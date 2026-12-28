package industries.angelic.wawelauth.wawelserver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import java.util.Arrays;
import java.util.UUID;

import org.junit.Test;

import com.mojang.authlib.GameProfile;

import industries.angelic.wawelauth.wawelcore.identity.ServerNames;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames.Entry;

public class ServerNameLookupTest {

    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();
    private final ServerNames names = new ServerNames(new ServerNames.Store() {

        @Override
        public Iterable<Entry> load() {
            return Arrays
                .asList(new Entry(first, "local", "Jack", "Jack"), new Entry(second, "Zeta", "NewName", "Jack_2"));
        }

        @Override
        public void save(Entry entry, boolean firstAdmission) {
            throw new AssertionError("A lookup must not change an assignment");
        }
    });

    @Test
    public void offlineNamesUseExactAssignmentsAndPreserveCase() {
        assertEquals(
            first,
            ServerNameLookup.onlineOrAssigned("jack", null, names)
                .getId());
        GameProfile other = ServerNameLookup.onlineOrAssigned("JACK_2", null, names);
        assertEquals(second, other.getId());
        assertEquals("Jack_2", other.getName());
        assertNull(ServerNameLookup.onlineOrAssigned("NewName", null, names));
        assertNull(ServerNameLookup.onlineOrAssigned("ack", null, names));
        assertNull(ServerNameLookup.onlineOrAssigned("Jack_", null, names));
    }

    @Test
    public void legacyCommandsRequireAnOnlineProfile() {
        GameProfile online = new GameProfile(first, "Jack");
        assertSame(online, ServerNameLookup.onlineOrAssigned("Jack", online, null));
        assertSame(online, ServerNameLookup.onlineOrAssigned("Jack", online, names));
        assertNull(ServerNameLookup.onlineOrAssigned("Jack", null, null));
    }

    @Test
    public void aPendingReservationIsNotAnOfflineTarget() {
        names.reserve(UUID.randomUUID(), "Other", "Jack");
        assertNull(ServerNameLookup.onlineOrAssigned("Jack_3", null, names));
    }
}
