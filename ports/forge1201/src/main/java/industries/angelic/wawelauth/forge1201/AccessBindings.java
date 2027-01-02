package industries.angelic.wawelauth.forge1201;

import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import industries.angelic.wawelauth.wawelcore.data.ProviderAwareUserListType;
import industries.angelic.wawelauth.wawelcore.storage.UserListProviderBindingDAO;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteUserListProviderBindingDAO;

import static industries.angelic.wawelauth.wawelcore.data.ProviderAwareUserListType.*;

/** An access grant may precede first admission. It pins an issuer, never a name. */
final class AccessBindings implements AutoCloseable {
    private SqliteDatabase owned;

    // External-only servers share the same permission records when Local Auth is enabled later.
    static AccessBindings open(Path config) {
        var db = new SqliteDatabase(config.resolve("data/wawelauth.db").toFile());
        try {
            db.initialize();
            var bindings = new AccessBindings(new SqliteUserListProviderBindingDAO(db));
            bindings.owned = db;
            return bindings;
        } catch (RuntimeException | Error failure) {
            db.close();
            throw failure;
        }
    }

    @Override public void close() {
        if (owned != null) owned.close();
    }

    private final UserListProviderBindingDAO store;
    private final Map<ProviderAwareUserListType, Map<UUID, String>> lists = new EnumMap<>(ProviderAwareUserListType.class);

    AccessBindings(UserListProviderBindingDAO store) {
        this.store = store;
        for (var type : new ProviderAwareUserListType[]{OPS, WHITELIST, BANS}) {
            lists.put(type, store.findAllProviderKeys(type));
        }
    }

    synchronized boolean pinned(ProviderAwareUserListType type, UUID id) {
        return lists.get(type).containsKey(id);
    }

    synchronized String issuer(UUID id) {
        String found = null;
        for (var list : lists.values()) {
            String issuer = list.get(id);
            if (issuer == null) continue;
            if (found != null && !issuer.equals(found))
                throw new IllegalStateException("Conflicting provider records for this UUID.");
            found = issuer;
        }
        return found;
    }

    synchronized void require(UUID id, String issuer) {
        String existing = issuer(id);
        if (existing != null && !existing.equals(issuer))
            throw new IllegalStateException("This profile UUID belongs to a different provider.");
    }

    synchronized void bind(ProviderAwareUserListType type, UUID id, String issuer) {
        require(id, issuer);
        store.putProviderKey(type, id, issuer);
        lists.get(type).put(id, issuer);
    }

    synchronized void retain(ProviderAwareUserListType type, Set<UUID> present) {
        for (var id : List.copyOf(lists.get(type).keySet())) {
            if (!present.contains(id)) remove(type, id);
        }
    }

    synchronized void remove(ProviderAwareUserListType type, UUID id) {
        store.delete(type, id);
        lists.get(type).remove(id);
    }
}
