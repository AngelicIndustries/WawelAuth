package industries.angelic.wawelauth.forge1201.client;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import industries.angelic.wawelauth.wawelclient.ServerCapabilities;
import industries.angelic.wawelauth.wawelclient.oauth.DeviceAuthorization;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;
import net.minecraftforge.fml.loading.FMLPaths;

/** Only the player's own configuration supplies login destinations. Ping data is a filter. */
record TrustedProvider(String name, String apiRoot) {
    private record Settings(List<TrustedProvider> providers) {}

    TrustedProvider {
        apiRoot = ProviderEndpoint.key(apiRoot);
        if (apiRoot == null || name == null || name.isBlank()) throw new IllegalArgumentException("Invalid provider");
        URI uri = URI.create(apiRoot);
        if (uri.getRawQuery() != null || uri.getRawFragment() != null ||
            (!"https".equals(uri.getScheme()) && !"127.0.0.1".equals(uri.getHost()) && !"[::1]".equals(uri.getHost()))) {
            throw new IllegalArgumentException("Provider requires an HTTPS API root");
        }
    }

    static List<TrustedProvider> configured() throws IOException {
        return load(FMLPaths.CONFIGDIR.get().resolve("wawelauth/client-providers.json"));
    }

    static List<TrustedProvider> load(Path file) throws IOException {
        if (Files.notExists(file)) return List.of();
        var settings = new Gson().fromJson(Files.readString(file), Settings.class);
        if (settings == null || settings.providers == null) throw new IOException("Missing providers");
        Map<String, TrustedProvider> providers = new LinkedHashMap<>();
        for (var provider : settings.providers) {
            if (provider == null || providers.put(provider.apiRoot, provider) != null) {
                throw new IOException("Invalid or repeated provider");
            }
        }
        return List.copyOf(providers.values());
    }

    DeviceAuthorization.Provider browser() {
        return DeviceAuthorization.Provider.forRoot(apiRoot);
    }

    boolean acceptedBy(ServerCapabilities server) {
        return server.getAcceptedProviders().stream().anyMatch(remote ->
            (apiRoot + "/sessionserver").equals(ProviderEndpoint.key(remote.getSessionServerUrl()))
            && (apiRoot + "/authserver").equals(ProviderEndpoint.key(remote.getAuthServerUrl())));
    }
}
