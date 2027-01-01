package industries.angelic.wawelauth.forge1201;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.config.FallbackServersConfig;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames;
import industries.angelic.wawelauth.wawelcore.ping.ProviderStatus;
import industries.angelic.wawelauth.wawelcore.ping.WawelPingPayload;
import industries.angelic.wawelauth.wawelcore.session.SessionVerifier;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;
import io.netty.channel.Channel;
import net.minecraft.network.Connection;

public final class LoginDirectory implements AutoCloseable {
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private final SessionVerifier sessions = SessionVerifier.forProxy(ignored -> {});
    private final List<FallbackServer> providers;
    private final ServerNames names;
    private final JsonObject advertisement;
    private final LocalHost host;

    private LoginDirectory(List<FallbackServer> providers, WorldNames store, LocalHost host) {
        this.host = host;
        this.providers = List.copyOf(providers);
        this.names = new ServerNames(store);
        this.advertisement = host == null ? WawelPingPayload.buildExternalPayload(this.providers) : host.advertisement();
    }

    public String status(String cachedStatus) {
        return ProviderStatus.decorate(cachedStatus, advertisement);
    }

    static boolean validName(String name) {
        return name != null && USERNAME.matcher(name).matches();
    }

    static LoginDirectory open(Path config, Path world, boolean online, String version) throws IOException {
        Path file = world.resolve("data/wawelauth-names.json");
        var local = LocalHost.settings(config.resolveSibling("server.json"));
        if (local == null && Files.notExists(config) && Files.notExists(file)) return null;
        if (!online) throw new IOException("Wawel Auth requires online-mode=true");
        List<FallbackServer> providers = List.of();
        if (!Files.notExists(config)) {
            var settings = new Gson().fromJson(Files.readString(config), FallbackServersConfig.class);
            if (settings == null) throw new IOException("Empty provider configuration");
            providers = settings.getEnabledFallbackServers();
        }
        if (local == null && providers.isEmpty()) throw new IOException("No enabled session providers");
        Set<String> issuers = new HashSet<>();
        if (local != null) issuers.add(ProviderEndpoint.sessionKeyFromRoot(local.getEffectiveApiRoot()));
        for (FallbackServer server : providers) {
            String key = ProviderEndpoint.configuredKey(server.getSessionServerUrl());
            if (key == null || !issuers.add(key)) throw new IOException("Missing, invalid or repeated session server");
            server.setSessionServerUrl(key);
            URI uri = URI.create(key);
            if (uri.getRawQuery() != null || uri.getRawFragment() != null
                || (!"https".equals(uri.getScheme()) && !"127.0.0.1".equals(uri.getHost()) && !"[::1]".equals(uri.getHost()))) {
                throw new IOException("Session servers require HTTPS or a loopback HTTP fixture and a plain base URL");
            }
        }
        // Existing worlds need an explicit ownership review before accepting a new issuer.
        Path players = world.resolve("playerdata");
        WorldNames store = new WorldNames(file);
        if (!Files.notExists(players)) {
            try (var files = Files.newDirectoryStream(players, "*.dat")) {
                for (Path path : files) {
                    String filename = path.getFileName().toString();
                    try {
                        UUID id = UUID.fromString(filename.substring(0, filename.length() - 4));
                        if (!store.contains(id)) throw new IOException("Existing player data needs a WA ownership migration");
                    } catch (IllegalArgumentException invalid) {
                        throw new IOException("Unrecognized player data needs a WA ownership review", invalid);
                    }
                }
            }
        }
        if (local != null) local.setFallbackServers(providers);
        LocalHost host = local == null ? null : new LocalHost(config.toAbsolutePath().getParent(), local, version);
        try {
            LoginDirectory directory = new LoginDirectory(providers, store, host);
            store.initialize();
            return directory;
        } catch (IOException | RuntimeException | Error failure) {
            if (host != null) host.close();
            throw failure;
        }
    }

    public void install(Channel channel, List<Connection> connections) {
        if (host != null) host.install(channel, connections);
    }

    @Override
    public void close() {
        if (host != null) host.close();
    }

    /** Only the vanilla authentication worker performs blocking provider I/O. */
    public GameProfile verify(String name, String serverId, InetAddress address) {
        if (!validName(name)) return null;
        String ip = address == null ? null : address.getHostAddress();
        var hit = sessions.verify(name, serverId, host == null ? null : host.verifier(ip),
            host == null ? null : host.sessionUrl, providers, ip);
        if (hit == null || !validName(hit.profile.name) || !name.equalsIgnoreCase(hit.profile.name)) return null;
        return new VerifiedProfile(hit);
    }

    // Carry the verified issuer on this connection until the server thread checks admission.
    private static final class VerifiedProfile extends GameProfile {
        private final String issuer;
        private final String sessionUrl;

        VerifiedProfile(SessionVerifier.Verified hit) {
            super(hit.profile.id, hit.profile.name);
            issuer = hit.issuer;
            sessionUrl = ProviderEndpoint.key(hit.sessionUrl);
            for (var item : hit.profile.properties) {
                getProperties().put(item.getName(), new Property(item.getName(), item.getValue(), item.getSignature()));
            }
        }
    }

    private static VerifiedProfile verified(GameProfile profile) {
        if (!(profile instanceof VerifiedProfile verified)) throw new IllegalStateException("Missing verified issuer.");
        return verified;
    }

    public GameProfile assigned(GameProfile profile, ServerNames.Entry entry) {
        // World ownership stays "local" across host changes. Clients identify the provider by its current endpoint.
        return ServerProfile.assigned(profile, entry, verified(profile).sessionUrl);
    }

    public ServerNames.Reservation reserve(GameProfile profile) {
        var verified = verified(profile);
        return names.reserve(verified.getId(), verified.issuer, verified.getName());
    }
}
