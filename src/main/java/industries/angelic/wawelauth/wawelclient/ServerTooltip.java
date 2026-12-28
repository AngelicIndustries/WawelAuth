package industries.angelic.wawelauth.wawelclient;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import industries.angelic.wawelauth.wawelclient.ServerCapabilities.AcceptedProviderDescriptor;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;

/** One hover over a server entry. Only the live ping decides which providers appear. */
public final class ServerTooltip {

    public static final class Provider {

        public final String name;
        public final String endpoint;
        public final boolean local;
        public final boolean selected;

        private Provider(String name, String endpoint, boolean local, boolean selected) {
            this.name = name;
            this.endpoint = endpoint;
            this.local = local;
            this.selected = selected;
        }
    }

    private final ServerCapabilities ping;
    public final String accountProvider;
    public final String accountRoot;
    public final List<Provider> providers;

    public boolean matches(ServerCapabilities current, String provider) {
        return current == ping && Objects.equals(provider, accountProvider);
    }

    public ServerTooltip(ServerCapabilities ping, String accountProvider, List<ClientProvider> known) {
        this.ping = ping;
        this.accountProvider = accountProvider;
        Map<String, List<ClientProvider>> byAuth = new LinkedHashMap<>();
        ClientProvider account = null;
        for (ClientProvider provider : known) {
            String url = ProviderEndpoint.key(provider.getAuthServerUrl());
            if (url != null) byAuth.computeIfAbsent(url, ignored -> new ArrayList<>())
                .add(provider);
            if (accountProvider != null && accountProvider.equals(provider.getName())) account = provider;
        }
        accountRoot = account == null || BuiltinProviders.isOfflineProvider(accountProvider) ? null
            : ProviderEndpoint.key(account.getApiRoot());
        if (ping == null || !ping.isWawelAuthAdvertised()) {
            providers = Collections.emptyList();
            return;
        }

        String localRoot = ping.isLocalAuthSupported() ? ProviderEndpoint.key(ping.getLocalAuthApiRoot()) : null;
        String localUrl = localRoot == null ? null : localRoot + "/authserver";
        List<Provider> rows = new ArrayList<>();
        if (localRoot != null) {
            boolean selected = account != null && ping.getLocalAuthPublicKeyFingerprint()
                .equalsIgnoreCase(account.getPublicKeyFingerprint());
            rows.add(new Provider(null, localRoot, true, selected));
        }

        // Match whole endpoints. A host can serve several providers under different paths.
        Map<String, AcceptedProviderDescriptor> endpoints = new LinkedHashMap<>();
        for (String url : ping.getAcceptedAuthServerUrls()) {
            String key = ProviderEndpoint.key(url);
            if (key != null) endpoints.put(key, null);
        }
        for (AcceptedProviderDescriptor descriptor : ping.getAcceptedProviders()) {
            String key = ProviderEndpoint.key(descriptor.getAuthServerUrl());
            if (key != null) endpoints.put(key, descriptor);
        }
        endpoints.forEach((url, descriptor) -> {
            if (url.equals(localUrl)) return;
            ClientProvider match = matchProvider(byAuth.get(url), descriptor);
            String label = match != null ? match.getName() : descriptor == null ? null : descriptor.getName();
            if (label == null) label = URI.create(url)
                .getRawAuthority();
            rows.add(
                new Provider(
                    label,
                    url,
                    false,
                    match != null && match.getName()
                        .equals(accountProvider)));
        });
        // Old payloads can have only names. Do not duplicate modern, endpoint-based entries.
        if (endpoints.isEmpty()) {
            for (String name : ping.getAcceptedProviderNames()) {
                rows.add(new Provider(name, null, false, name.equalsIgnoreCase(accountProvider)));
            }
        }
        providers = Collections.unmodifiableList(rows);
    }

    // A launcher can point several providers at one auth URL. Never let database order decide the label.
    private static ClientProvider matchProvider(List<ClientProvider> candidates,
        AcceptedProviderDescriptor descriptor) {
        if (candidates == null) return null;
        if (candidates.size() == 1) return candidates.get(0);
        String session = descriptor == null ? null : ProviderEndpoint.key(descriptor.getSessionServerUrl());
        if (session == null) return null;
        ClientProvider match = null;
        for (ClientProvider candidate : candidates) {
            if (!session.equals(ProviderEndpoint.key(candidate.getSessionServerUrl()))) continue;
            if (match != null) return null;
            match = candidate;
        }
        return match;
    }
}
