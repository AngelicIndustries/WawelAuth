package industries.angelic.wawelauth.wawelclient;

import java.io.IOException;
import java.net.URI;
import java.security.GeneralSecurityException;
import java.util.Objects;

import com.google.gson.JsonObject;

import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.data.ProviderType;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilRequestException;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;

/** An announcement is an offer. Only a reviewed, independently verified offer may add a provider. */
public final class LocalProviderTrust {

    public final String root, fingerprint;
    public final TrustedProvider known;
    public final boolean conflict;

    private LocalProviderTrust(String root, String fingerprint, TrustedProvider known, boolean conflict) {
        this.root = root;
        this.fingerprint = fingerprint;
        this.known = known;
        this.conflict = conflict;
    }

    /** Read-only. Invalid offers must not prevent normal provider selection. */
    public static LocalProviderTrust inspect(AccountStore store, ServerCapabilities server) {
        if (server == null || !server.isWawelAuthAdvertised()) return null;
        return inspect(store, server, false);
    }

    /** A cached announcement or loopback test endpoint can identify an existing provider, never establish trust. */
    public static TrustedProvider saved(AccountStore store, ServerCapabilities server) {
        LocalProviderTrust local = inspect(store, server, true);
        return local == null ? null : local.known;
    }

    public static boolean matchesSaved(AccountStore store, ServerCapabilities server, ClientProvider selected) {
        TrustedProvider current = saved(store, server);
        return current != null && selected != null
            && current.name()
                .equals(selected.getName())
            && current.sameEndpoints(TrustedProvider.from(selected));
    }

    private static LocalProviderTrust inspect(AccountStore store, ServerCapabilities server, boolean savedOnly) {
        if (store == null || server == null || !server.isLocalAuthSupported()) return null;
        String root = ProviderEndpoint.key(server.getLocalAuthApiRoot());
        String fingerprint = server.getLocalAuthPublicKeyFingerprint();
        if (root == null || fingerprint == null || !root.matches("[!-~]+") || !fingerprint.matches("[a-f0-9]{64}"))
            return null;
        URI uri = URI.create(root);
        if (!"https".equals(uri.getScheme()) && !(savedOnly && "http".equals(uri.getScheme())
            && ("127.0.0.1".equals(uri.getHost()) || "[::1]".equals(uri.getHost())))) return null;
        if (uri.getRawQuery() != null || uri.getRawFragment() != null
            || !uri.equals(uri.normalize())
            || uri.getPort() > 65535
            || uri.getPort() == 0) return null;
        String advertised = server.getLocalAuthPublicKeyBase64();
        if (advertised != null && !fingerprint.equals(ProviderRegistry.computeKeyFingerprint(advertised))) return null;
        return lookup(store, root, fingerprint);
    }

    private static LocalProviderTrust lookup(AccountStore store, String root, String fingerprint) {
        TrustedProvider match = null;
        for (ClientProvider entry : store.registry.listProviders()) {
            ClientProvider provider = store.registry.applyRuntimeOverrides(entry);
            boolean sameRoot = root.equals(ProviderEndpoint.key(provider.getApiRoot()));
            boolean sameKey = fingerprint.equalsIgnoreCase(provider.getPublicKeyFingerprint());
            if (!sameRoot && !sameKey) continue;
            TrustedProvider target = TrustedProvider.from(provider);
            if (match != null || !sameRoot
                || !sameKey
                || provider.getType() != ProviderType.CUSTOM
                || !root.equals(ProviderEndpoint.key(provider.getServicesUrl()))
                || !new TrustedProvider(provider.getName(), root).sameEndpoints(target)
                || (provider.getPublicKeyBase64() != null
                    && !fingerprint.equals(ProviderRegistry.computeKeyFingerprint(provider.getPublicKeyBase64())))) {
                return new LocalProviderTrust(root, fingerprint, null, true);
            }
            match = target;
        }
        return new LocalProviderTrust(root, fingerprint, match, false);
    }

    public boolean current(AccountStore store, TrustedProvider provider) {
        LocalProviderTrust live = lookup(store, root, fingerprint);
        return live.known != null && live.known.name()
            .equals(provider.name()) && live.known.sameEndpoints(provider);
    }

    public boolean stillOffered(AccountStore store, ServerCapabilities live) {
        return matches(inspect(store, live));
    }

    private boolean matches(LocalProviderTrust other) {
        return !conflict && other != null
            && !other.conflict
            && root.equals(other.root)
            && fingerprint.equals(other.fingerprint)
            && Objects.equals(known == null ? null : known.name(), other.known == null ? null : other.known.name());
    }

    /** Run off the UI thread after consent. Re-read the announcement before contacting the approved HTTPS root. */
    public Verified verify(AccountStore store, ServerCapabilities fresh) throws IOException, YggdrasilRequestException {
        if (!stillOffered(store, fresh)) throw new IllegalStateException("Local provider changed");
        ClientProvider existing = known == null ? null : store.registry.getProvider(known.name());
        return verifyMetadata(store, store.http.getMetadataAtRoot(existing, root + "/"));
    }

    Verified verifyMetadata(AccountStore store, JsonObject metadata) throws IOException {
        String name = known == null
            ? new LocalAuthProviderResolver(store.providers).resolveProviderName(root, fingerprint, null)
            : known.name();
        ClientProvider draft = ProviderRegistry.fromMetadata(name, root, metadata);
        if (!fingerprint.equals(draft.getPublicKeyFingerprint())) throw new IOException("Local provider key mismatch");
        draft.setManualEntry(false);
        try {
            TrustedProvider.from(draft)
                .signatureKey(draft.getPublicKeyBase64());
        } catch (GeneralSecurityException invalid) {
            throw new IOException("Invalid local provider key", invalid);
        }
        return new Verified(store, draft, metadata);
    }

    public final class Verified {

        private final AccountStore store;
        private final ClientProvider draft;
        public final AccountActions actions;

        private Verified(AccountStore store, ClientProvider draft, JsonObject metadata) {
            this.store = store;
            this.draft = draft;
            ClientProvider target = known == null ? draft : store.registry.getProvider(known.name());
            AccountActions policy = AccountActionPolicy.beforeProbe(target);
            actions = policy == AccountActions.PENDING ? AccountActionPolicy.fromMetadata(target, metadata) : policy;
        }

        /** Only commit while the review is still open. Never overwrite a manual provider or its proxy settings. */
        public TrustedProvider accept() {
            if (!matches(lookup(store, root, fingerprint))) throw new IllegalStateException("Local provider changed");
            if (known != null) return known;
            store.registry.persistProvider(draft);
            return TrustedProvider.from(draft);
        }
    }
}
