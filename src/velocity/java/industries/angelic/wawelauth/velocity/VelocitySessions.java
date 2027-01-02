package industries.angelic.wawelauth.velocity;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import com.google.gson.Gson;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.util.GameProfile;

import industries.angelic.wawelauth.wawelcore.data.ProfileProperty;
import industries.angelic.wawelauth.wawelcore.data.UuidUtil;
import industries.angelic.wawelauth.wawelcore.identity.ProxyRoster;
import industries.angelic.wawelauth.wawelcore.session.ProfileHints;
import industries.angelic.wawelauth.wawelcore.session.ProxyLogins;
import industries.angelic.wawelauth.wawelcore.session.SessionVerifier;

/** Local hasJoined service for Velocity. Only the matching online login can consume a reservation. */
final class VelocitySessions implements AutoCloseable {

    static final String NAMES = ProfileHints.NAMES;
    private final ProxyRoster<Player> roster;
    private static final String PATH = "/session/minecraft/hasJoined";
    private static final Gson JSON = new Gson();
    private final VelocitySettings settings;
    private final HttpServer service;
    private final SessionVerifier verifier = SessionVerifier.forProxy(ignored -> {});
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(
        4,
        4,
        0,
        TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(32),
        Thread.ofPlatform()
            .daemon()
            .name("WA session lookup ", 1)
            .factory());
    private final ProxyLogins<Player> pending;

    VelocitySessions(VelocitySettings settings, ProxyRoster<Player> roster, String endpoint) throws IOException {
        this.settings = settings;
        this.roster = roster;
        pending = new ProxyLogins<>(roster, System::nanoTime, TimeUnit.SECONDS.toNanos(15));
        int port = localPort(endpoint);
        service = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 16);
        service.setExecutor(workers);
        service.createContext(PATH, this::handle);
        service.start();
    }

    static int localPort(String endpoint) {
        int port = endpoint == null ? -1
            : URI.create(endpoint)
                .getPort();
        if (port < 1 || port > 65535 || !endpoint.equals("http://127.0.0.1:" + port + PATH))
            throw new IllegalArgumentException("Set -Dmojang.sessionserver=http://127.0.0.1:<port>" + PATH);
        return port;
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            URI uri = exchange.getRequestURI();
            Map<String, String> query = parse(uri.getRawQuery());
            if (!"GET".equals(exchange.getRequestMethod()) || !PATH.equals(uri.getRawPath()) || query == null) {
                exchange.sendResponseHeaders(400, -1);
                return;
            }
            var verified = verifier
                .verifyFallbacks(query.get("username"), query.get("serverId"), settings.fallbackServers());
            if (verified == null || !verified.profile.name.equalsIgnoreCase(query.get("username"))) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            String assigned;
            try {
                assigned = pending.prepare(verified);
            } catch (IllegalStateException refused) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            // Legacy 1.7.10 forwarding needs signatures. Transfer metadata belongs only to the proxy.
            var signed = verified.profile.properties.stream()
                .filter(ProfileProperty::hasSignature)
                .filter(
                    property -> !property.getName()
                        .startsWith("wawelauth:"))
                .toList();
            try {
                byte[] response = JSON
                    .toJson(
                        Map.of("id", UuidUtil.toUnsigned(verified.profile.id), "name", assigned, "properties", signed))
                    .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders()
                    .set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody()
                    .write(response);
            } catch (IOException | RuntimeException aborted) {
                pending.discard(query.get("serverId"));
                throw aborted;
            }
        }
    }

    static Map<String, String> parse(String raw) {
        if (raw == null || raw.length() > 1024) return null;
        Map<String, String> query = new HashMap<>();
        try {
            for (String pair : raw.split("&", -1)) {
                int at = pair.indexOf('=');
                if (at <= 0 || query
                    .put(pair.substring(0, at), URLDecoder.decode(pair.substring(at + 1), StandardCharsets.UTF_8))
                    != null) return null;
            }
        } catch (IllegalArgumentException malformed) {
            return null;
        }
        String name = query.getOrDefault("username", "");
        if (name.isBlank() || name.length() > 16
            || name.chars()
                .anyMatch(Character::isISOControl)
            || !query.getOrDefault("serverId", "")
                .matches("-?[0-9a-f]{1,40}"))
            return null;
        return query;
    }

    boolean login(String hash, Player player) {
        var verified = pending.attach(hash, player, player.getUniqueId(), player.getUsername());
        if (player.getProtocolVersion() != ProtocolVersion.MINECRAFT_1_20) return true;
        // Modern clients consume provider hints on the profile itself, including other players in Tab.
        var properties = new ArrayList<>(player.getGameProfileProperties());
        boolean capable = properties.stream()
            .anyMatch(p -> NAMES.equals(p.getName()) && "1".equals(p.getValue()));
        if (capable) roster.assignedNamesSupported(player);
        properties.removeIf(
            property -> property.getName()
                .startsWith("wawelauth:"));
        if (!capable && !verified.profile.name.equals(player.getUsername())) return false;
        boolean textures = properties.stream()
            .anyMatch(p -> "textures".equals(p.getName()));
        ProfileHints.publish(
            verified.profile.name,
            player.getUsername(),
            verified.issuer,
            textures,
            (key, value) -> properties.add(new GameProfile.Property(key, value, "")));
        player.setGameProfileProperties(properties);
        return true;
    }

    void discard(String hash) {
        pending.discard(hash);
    }

    void expire() {
        pending.expire();
    }

    @Override
    public void close() {
        pending.close();
        service.stop(0);
        workers.shutdownNow();
    }
}
