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
        Map<String, List<ClientProvider>> bySession = new LinkedHashMap<>();
        ClientProvider account = null;
        for (ClientProvider provider : known) {
            String url = ProviderEndpoint.key(provider.getAuthServerUrl());
            if (url != null) byAuth.computeIfAbsent(url, ignored -> new ArrayList<>())
                .add(provider);
            String session = ProviderEndpoint.key(provider.getSessionServerUrl());
            if (session != null) bySession.computeIfAbsent(session, ignored -> new ArrayList<>())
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

        List<AcceptedProviderDescriptor> endpoints = ping.accountProviders();
        for (AcceptedProviderDescriptor descriptor : endpoints) {
            String auth = ProviderEndpoint.key(descriptor.getAuthServerUrl());
            if (localUrl != null && localUrl.equals(auth)) continue;
            String session = ProviderEndpoint.key(descriptor.getSessionServerUrl());
            List<ClientProvider> matches = session == null ? byAuth.get(auth) : bySession.get(session);
            ClientProvider match = matches != null && matches.size() == 1 ? matches.get(0) : null;
            String url = auth != null ? auth : session;
            String label = match != null ? match.getName() : descriptor.getName();
            if (label == null) label = URI.create(url)
                .getRawAuthority();
            rows.add(
                new Provider(
                    label,
                    url,
                    false,
                    match != null && match.getName()
                        .equals(accountProvider)));
        }
        // Old payloads can have only names. Do not duplicate modern, endpoint-based entries.
        if (endpoints.isEmpty()) {
            for (String name : ping.getAcceptedProviderNames()) {
                rows.add(new Provider(name, null, false, name.equalsIgnoreCase(accountProvider)));
            }
        }
        providers = Collections.unmodifiableList(rows);
    }
}
