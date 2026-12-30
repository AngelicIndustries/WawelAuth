package industries.angelic.wawelauth.velocity;

import java.io.IOException;
import java.io.Reader;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.google.gson.Gson;

import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.config.RegistrationPolicy;
import industries.angelic.wawelauth.wawelcore.ping.ProviderAdvertisement;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;

/** The same ordered provider list drives verification and the clients' provider announcements. */
record VelocitySettings(String bind, List<FallbackServer> fallbackServers, boolean galacticraft, boolean enderStorage)
    implements ProviderAdvertisement {

    static VelocitySettings load(Path directory) throws IOException {
        try (Reader reader = Files.newBufferedReader(directory.resolve("velocity.json"))) {
            VelocitySettings settings = new Gson().fromJson(reader, VelocitySettings.class);
            if (settings == null) throw new IOException("Empty velocity.json");
            return settings;
        }
    }

    VelocitySettings {
        if (bind == null || bind.isBlank())
            throw new IllegalArgumentException("Missing private admission bind address");
        if (fallbackServers == null) throw new IllegalArgumentException("Missing fallbackServers");
        fallbackServers = fallbackServers.stream()
            .filter(FallbackServer::isEnabled)
            .toList();
        if (fallbackServers.isEmpty()) throw new IllegalArgumentException("Enable at least one trusted provider");
        Set<String> issuers = new HashSet<>();
        for (FallbackServer provider : fallbackServers) {
            String url = provider.getSessionServerUrl();
            String key = ProviderEndpoint.key(url);
            if (key == null || !issuers.add(key))
                throw new IllegalArgumentException("Invalid or duplicate session server");
            URI uri = URI.create(url);
            if (uri.getQuery() != null || uri.getFragment() != null
                || uri.getPort() == 0
                || uri.getPort() > 65535
                || (!"https".equalsIgnoreCase(uri.getScheme()) && !"127.0.0.1".equals(uri.getHost()))) {
                throw new IllegalArgumentException("Expected an HTTPS session server or local 127.0.0.1 issuer");
            }
        }
    }

    public boolean isLocalAuthEnabled() {
        return false;
    }

    public String getEffectiveApiRoot() {
        return null;
    }

    public List<String> getSkinDomains() {
        return List.of();
    }

    public RegistrationPolicy getRegistrationPolicy() {
        return RegistrationPolicy.CLOSED;
    }

    public List<FallbackServer> getFallbackServers() {
        return fallbackServers;
    }
}
