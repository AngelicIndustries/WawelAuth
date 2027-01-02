package industries.angelic.wawelauth.forge1201;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import industries.angelic.wawelauth.wawelcore.WawelCore;
import industries.angelic.wawelauth.wawelcore.config.ServerConfig;
import industries.angelic.wawelauth.wawelcore.ping.WawelPingPayload;
import industries.angelic.wawelauth.wawelcore.session.SessionVerifier;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteUserListProviderBindingDAO;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;
import industries.angelic.wawelauth.wawelnet.HttpRequestHandler;
import industries.angelic.wawelauth.wawelnet.HttpRouter;
import industries.angelic.wawelauth.wawelnet.HttpsContextProvider;
import industries.angelic.wawelauth.wawelnet.ProtocolSwitchHandler;
import industries.angelic.wawelauth.wawelserver.AdminHost;
import industries.angelic.wawelauth.wawelserver.LocalAuthService;
import industries.angelic.wawelauth.wawelserver.LocalAdmin;
import industries.angelic.wawelauth.wawelserver.PublicPageService;
import io.netty.channel.Channel;
import net.minecraft.network.Connection;
import net.minecraftforge.server.ServerLifecycleHooks;

/** Dedicated-server lifetime of the local provider. No second listening socket. */
final class LocalHost implements HttpRequestHandler.Host, AutoCloseable {
    private final ServerConfig config;
    private final SqliteDatabase database;
    private final LocalAuthService service;
    private final ExecutorService workers;
    final String sessionUrl;
    final AccessBindings access;

    private static boolean enabled(JsonObject fields, String option) {
        var flag = fields.get(option);
        return flag != null && flag.isJsonPrimitive() && flag.getAsJsonPrimitive().isBoolean() && flag.getAsBoolean();
    }

    static ServerConfig settings(Path path) throws IOException {
        if (Files.notExists(path)) return null;
        var gson = new Gson();
        var fields = gson.fromJson(Files.readString(path), JsonObject.class);
        ServerConfig config = gson.fromJson(fields, ServerConfig.class);
        if (config == null) throw new IOException("Empty server.json");
        if (!config.isWawelAuthEnabled() || !config.isLocalAuthEnabled()) return null;
        // Earlier modern installs served only the account API. Publishing player details requires an explicit opt-in.
        config.setPublicPageEnabled(enabled(fields, "enablePublicPage"));
        config.setPublicInfoApiEnabled(enabled(fields, "enablePublicInfoApi"));
        config.getAdmin().setEnabled(fields.has("admin") && fields.get("admin").isJsonObject()
            && enabled(fields.getAsJsonObject("admin"), "enabled"));
        config.validateOrThrow();
        if (config.getRegistrationPolicy() == null) throw new IOException("Unknown Local Auth registration policy");
        String root = ProviderEndpoint.key(config.getEffectiveApiRoot());
        if (!config.getHttp().isHttpsEnabled() || root == null || !root.startsWith("https://")) {
            throw new IOException("Local Auth requires HTTPS, an HTTPS publicBaseUrl and a relative apiRoot");
        }
        URI origin = URI.create(config.getPublicBaseUrl());
        if (!origin.getRawPath().isEmpty() || origin.getPort() == 0 || origin.getPort() > 65535
                || root.contains("?") || root.contains("#")) {
            throw new IOException("Use an HTTPS origin for publicBaseUrl and a plain path for apiRoot");
        }
        config.ensureApiRootInSkinDomains();
        return config;
    }

    LocalHost(Path directory, ServerConfig config, String version) throws IOException {
        this.config = config;
        sessionUrl = ProviderEndpoint.sessionKeyFromRoot(config.getEffectiveApiRoot());
        Path data = Files.createDirectories(directory.resolve("data"));
        database = new SqliteDatabase(data.resolve("wawelauth.db").toFile());
        try {
            HttpsContextProvider.prepareForStartup(config, directory.toFile(), message -> {
                throw new IllegalStateException("The stored HTTPS certificate needs new hostnames. "
                    + "Restore the previous server address or back up and move https-cert.der and https-private.der "
                    + "out of config/wawelauth/data before restarting. Clients will need to review the new certificate.");
            });
            database.initialize();
            service = new LocalAuthService(data.toFile(), database, config, version, this::invalidate, this::debug);
            access = new AccessBindings(new SqliteUserListProviderBindingDAO(database));
            if (config.getAdmin().isEnabled()) {
                service.registerAdmin(config, new ForgeAdminHost(ServerLifecycleHooks.getCurrentServer(),
                    directory.toFile(), version, this, service, database, config.getFallbackServers()));
            }
            if (config.isPublicPageEnabled() || config.isPublicInfoApiEnabled()) {
                var site = new PublicPageService(config,
                    new PublicHost(ServerLifecycleHooks.getCurrentServer(), directory.toFile(), version, service, config.getFallbackServers()));
                site.registerRoutes(service.getRouter());
            }
            HttpsContextProvider.startMonitoring();
            workers = LocalAuthService.newHttpWorkerPool();
        } catch (RuntimeException | Error failure) {
            HttpsContextProvider.shutdown();
            database.close();
            throw failure;
        }
    }

    // Read and enqueue in order even if a skin upload and a cape deletion finish together.
    synchronized void invalidate(UUID id) {
        var server = ServerLifecycleHooks.getCurrentServer();
        var directory = WawelForge.directory();
        if (server == null || directory == null || !directory.localOwner(this, id)) return;
        var property = service.signedTextures(id);
        if (property == null) return;
        var update = new TextureUpdate(id, property.getValue(), property.getSignature());
        server.execute(() -> {
            if (WawelForge.directory() == directory) update.publish(server, sessionUrl);
        });
    }

    void admin(LocalAdmin.Reply reply, String sender, boolean console, String[] args) {
        service.admin().execute(reply, sender, console, workers, args);
    }

    AdminHost.Profile profile(String name) {
        return service.localProfile(name);
    }

    String localName(UUID id) {
        return service.localName(id);
    }

    JsonObject advertisement() {
        return WawelPingPayload.buildServerPayload(config, service.getKeyManager().getPublicKeyBase64());
    }

    SessionVerifier.Local verifier(String ip) {
        return (name, serverId) -> service.consumeLocalHasJoinedProfile(name, serverId, ip);
    }

    void install(Channel channel, List<Connection> connections) {
        ProtocolSwitchHandler.install(channel, connections, Connection.class, config.getHttp(), true,
            () -> new HttpRequestHandler(this));
    }

    @Override public HttpRouter getRouter() { return service.getRouter(); }
    @Override public ExecutorService getHttpWorkerPool() { return workers; }
    @Override public String getApiLocationHeaderValue() {
        String prefix = config.getApiRoutePrefix();
        return prefix.isEmpty() ? "/" : prefix;
    }

    @Override public void debug(String message) { WawelCore.LOG.debug(message); }

    @Override
    public void close() {
        HttpsContextProvider.shutdown();
        workers.shutdown();
        try {
            if (!workers.awaitTermination(10, TimeUnit.SECONDS)) workers.shutdownNow();
        } catch (InterruptedException interrupted) {
            workers.shutdownNow();
            Thread.currentThread().interrupt();
        } finally {
            database.close();
        }
    }
}
