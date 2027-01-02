package industries.angelic.wawelauth.wawelclient;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.data.ProviderType;

/** A snapshot of this instance's saved servers. Absence only warrants a question, never automatic removal. */
public final class LocalProviderReferences {

    private final Set<String> names = new HashSet<>();
    private final Set<String> fingerprints = new HashSet<>();

    public static boolean managed(ClientProvider provider) {
        return provider != null && provider.getType() == ProviderType.CUSTOM && !provider.isManualEntry();
    }

    private static String key(String value) {
        return value == null ? ""
            : value.trim()
                .toLowerCase(Locale.ROOT);
    }

    public void add(String name, String fingerprint) {
        String n = key(name);
        String f = key(fingerprint);
        if (!n.isEmpty()) names.add(n);
        if (!f.isEmpty()) fingerprints.add(f);
    }

    public boolean contains(ClientProvider provider) {
        return provider != null && (names.contains(key(provider.getName()))
            || fingerprints.contains(key(provider.getPublicKeyFingerprint())));
    }

    /** A stale binding and a newer issuer may point at different providers. Never guess between them. */
    public ClientProvider candidate(Iterable<ClientProvider> providers, LocalProviderReferences removed) {
        return removed.uniqueProvider(providers, this);
    }

    public static String connectedProvider(Iterable<ClientProvider> providers, String fingerprint) {
        LocalProviderReferences reference = new LocalProviderReferences();
        reference.add(null, fingerprint);
        ClientProvider match = reference.uniqueProvider(providers, null);
        return match == null ? null : match.getName();
    }

    private ClientProvider uniqueProvider(Iterable<ClientProvider> providers, LocalProviderReferences excluded) {
        ClientProvider result = null;
        for (ClientProvider provider : providers) {
            if (!managed(provider) || !contains(provider) || excluded != null && excluded.contains(provider)) continue;
            if (result != null) return null;
            result = provider;
        }
        return result;
    }
}
