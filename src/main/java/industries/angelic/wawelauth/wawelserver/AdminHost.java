package industries.angelic.wawelauth.wawelserver;

import java.io.File;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.data.ProviderAwareUserListType;

/** The panel owns the HTTP contract. The host owns player lookups, permissions and game thread access. */
public interface AdminHost {

    final class Profile {

        public final UUID id;
        public final String name, provider;

        public Profile(UUID id, String name, String provider) {
            this.id = id;
            this.name = name;
            this.provider = provider;
        }
    }

    String version();

    File configDir();

    File serverFile(String name);

    void invalidate(UUID id);

    boolean onServerThread();

    void schedule(Runnable task);

    void transaction(Runnable task);

    int kick(LinkedHashSet<UUID> ids, LinkedHashSet<String> names, String reason);

    Profile resolve(String username, String provider, FallbackServer fallback);

    boolean whitelistEnabled();

    void whitelistEnabled(boolean enabled);

    List<Profile> entries(ProviderAwareUserListType type);

    void add(ProviderAwareUserListType type, Profile profile);

    void remove(ProviderAwareUserListType type, Profile profile);

    void checkNewUuid(UUID id);
}
