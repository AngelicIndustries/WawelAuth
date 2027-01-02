package industries.angelic.wawelauth.forge1201;

import java.util.UUID;

import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteUserListProviderBindingDAO;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static industries.angelic.wawelauth.wawelcore.data.ProviderAwareUserListType.BANS;
import static industries.angelic.wawelauth.wawelcore.data.ProviderAwareUserListType.OPS;
import static industries.angelic.wawelauth.wawelcore.data.ProviderAwareUserListType.WHITELIST;
import static org.junit.Assert.*;

public class AccessBindingsTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void externalOnlyBindingsFollowEachSavedListAcrossRestarts() {
        var config = temporary.getRoot().toPath();
        var id = UUID.randomUUID();
        try (var access = AccessBindings.open(config)) {
            access.bind(BANS, id, "first");
            access.bind(WHITELIST, id, "first");
        }
        try (var access = AccessBindings.open(config)) {
            assertThrows(IllegalStateException.class, () -> access.bind(OPS, id, "second"));
            access.retain(WHITELIST, java.util.Set.of());
            assertFalse(access.pinned(WHITELIST, id));
            assertTrue(access.pinned(BANS, id));
            access.remove(BANS, id);
        }
        try (var access = AccessBindings.open(config)) {
            assertNull(access.issuer(id));
        }
    }

    @Test
    public void bothGrantsMustAgreeAndRemovingOneCannotReleaseTheOther() throws Exception {
        var database = new SqliteDatabase(temporary.newFile());
        try {
            database.initialize();
            var store = new SqliteUserListProviderBindingDAO(database);
            var access = new AccessBindings(store);
            UUID id = UUID.randomUUID();
            String other = "https://other.example/sessionserver";
            access.bind(WHITELIST, id, "local");
            assertThrows(IllegalStateException.class, () -> access.bind(OPS, id, other));
            access.bind(OPS, id, "local");
            var loaded = new AccessBindings(store);
            loaded.remove(WHITELIST, id);
            assertThrows(IllegalStateException.class, () -> loaded.require(id, other));
            loaded.require(id, "local");
            loaded.remove(OPS, id);
            assertNull(new AccessBindings(store).issuer(id));
        } finally {
            database.close();
        }
    }
}
