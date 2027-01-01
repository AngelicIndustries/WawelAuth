package industries.angelic.wawelauth.forge1201;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

import industries.angelic.wawelauth.wawelcore.data.ProviderAwareUserListType;
import industries.angelic.wawelauth.wawelcore.storage.UserListProviderBindingDAO;

import static industries.angelic.wawelauth.wawelcore.data.ProviderAwareUserListType.*;

/** An access grant may precede first admission. It pins an issuer, never a name. */
final class AccessBindings {
    private final UserListProviderBindingDAO store;
    private final Map<ProviderAwareUserListType, Map<UUID, String>> lists = new EnumMap<>(ProviderAwareUserListType.class);

    AccessBindings(UserListProviderBindingDAO store) {
        this.store = store;
        lists.put(OPS, store.findAllProviderKeys(OPS));
        lists.put(WHITELIST, store.findAllProviderKeys(WHITELIST));
    }

    synchronized String issuer(UUID id) {
        String op = lists.get(OPS).get(id);
        String allowed = lists.get(WHITELIST).get(id);
        if (op != null && allowed != null && !op.equals(allowed))
            throw new IllegalStateException("Conflicting provider records for this UUID.");
        return op == null ? allowed : op;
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

    synchronized void remove(ProviderAwareUserListType type, UUID id) {
        store.delete(type, id);
        lists.get(type).remove(id);
    }
}
