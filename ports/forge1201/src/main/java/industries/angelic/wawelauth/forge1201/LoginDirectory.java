package industries.angelic.wawelauth.forge1201;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.config.FallbackServersConfig;
import industries.angelic.wawelauth.wawelcore.data.UuidUtil;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames;
import industries.angelic.wawelauth.wawelcore.ping.ProviderStatus;
import industries.angelic.wawelauth.wawelcore.ping.WawelPingPayload;
import industries.angelic.wawelauth.wawelcore.session.SessionVerifier;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;
import industries.angelic.wawelauth.wawelserver.LocalAdmin;
import io.netty.channel.Channel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.world.scores.Scoreboard;

public final class LoginDirectory implements AutoCloseable {
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private final SessionVerifier sessions = SessionVerifier.forProxy(ignored -> {});
    // A status ping and a login each read one complete policy, even during a live edit.
    private record Access(List<FallbackServer> providers, boolean offline, JsonObject advertisement) {}
    private volatile Access access;
    private final ServerNames names;
    private Scoreboard scoreboard;
    private Map<String, String> scoreboardMoves = Map.of();
    private final LocalHost host;
    final AccessBindings bindings;
    final QualifiedCommands commands;
    private final Lan lan;

    private record Lan(Path players, GameProfile owner, String ownerSession) {}
    private volatile Property ownerTexture;

    private LoginDirectory(List<FallbackServer> providers, WorldNames store, LocalHost host,
                           AccessBindings bindings, Lan lan, boolean offline) {
        this.lan = lan;
        this.host = host;
        this.bindings = bindings;
        this.commands = lan == null ? new QualifiedCommands(this, providers, host) : null;
        this.access = policy(providers, offline, host);
        this.names = new ServerNames(store);
    }

    private static Access policy(List<FallbackServer> providers, boolean offline, LocalHost host) {
        var copy = List.copyOf(providers);
        return new Access(copy, offline, host == null ? WawelPingPayload.buildExternalPayload(copy) : host.advertisement());
    }

    public void updateLanAccess(List<FallbackServer> providers, boolean offline) throws IOException {
        if (lan == null) throw new IllegalStateException("No LAN world");
        validate(providers, null);
        access = policy(providers, offline, null);
    }

    public String status(String cachedStatus) {
        return ProviderStatus.decorate(cachedStatus, access.advertisement);
    }

    static boolean validName(String name) {
        return name != null && USERNAME.matcher(name).matches();
    }

    static LoginDirectory open(Path config, Path world, boolean online, String version) throws IOException {
        return open(config, world, online, version, world.toAbsolutePath().getParent());
    }

    static LoginDirectory open(Path config, Path world, boolean online, String version, Path root) throws IOException {
        Path file = world.resolve("data/wawelauth-names.json");
        var local = LocalHost.settings(config.resolveSibling("server.json"));
        if (local == null && Files.notExists(config) && Files.notExists(file)
            && Files.notExists(world.resolve(WorldReview.PATH))) return null;
        if (!online) throw new IOException("Wawel Auth requires online-mode=true");
        List<FallbackServer> providers = List.of();
        if (!Files.notExists(config)) {
            var settings = new Gson().fromJson(Files.readString(config), FallbackServersConfig.class);
            if (settings == null) throw new IOException("Empty provider configuration");
            providers = settings.getEnabledFallbackServers();
        }
        if (local == null && providers.isEmpty()) throw new IOException("No enabled session providers");
        validate(providers, local == null ? null : local.getEffectiveApiRoot());
        WorldNames store = new WorldNames(file);
        if (local != null) local.setFallbackServers(providers);
        LocalHost host = local == null ? null : new LocalHost(config.toAbsolutePath().getParent(), local, version);
        var bindings = host == null ? AccessBindings.open(config.toAbsolutePath().getParent()) : host.access;
        try {
            var moves = WorldReview.apply(world, root, store, providers, host, bindings);
            LoginDirectory directory = new LoginDirectory(providers, store, host, bindings, null, false);
            directory.scoreboardMoves = moves;
            store.initialize();
            return directory;
        } catch (IOException | RuntimeException | Error failure) {
            bindings.close();
            if (host != null) host.close();
            throw failure;
        }
    }

    private static void validate(List<FallbackServer> providers, String localRoot) throws IOException {
        Set<String> issuers = new HashSet<>();
        if (localRoot != null) issuers.add(ProviderEndpoint.sessionKeyFromRoot(localRoot));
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
    }

    static LoginDirectory lan(Path world, GameProfile owner, String ownerSession, List<FallbackServer> providers,
                              boolean offline) throws IOException {
        validate(providers, null);
        var store = new WorldNames(world.resolve("wawelauth/lan-names.json"));
        store.initialize();
        var lan = new Lan(world.resolve("playerdata"), owner, ownerSession);
        return new LoginDirectory(providers, store, null, null, lan, offline);
    }

    void admin(LocalAdmin.Reply reply, String sender, boolean console, String[] args) {
        if (host == null) reply.error("Local Auth is disabled.");
        else host.admin(reply, sender, console, args);
    }

    void attachBoard(Scoreboard board) {
        scoreboard = board;
    }

    public boolean loadBoard(Scoreboard board, CompoundTag data) {
        if (board != scoreboard) return false;
        boolean changed = !scoreboardMoves.isEmpty() || !data.contains(ScoreboardData.OWNERS);
        ScoreboardData.rename(data, scoreboardMoves);
        scoreboardMoves = Map.of();
        return changed;
    }

    public void saveBoard(Scoreboard board, CompoundTag data) {
        if (board == scoreboard) ScoreboardData.save(data, names);
    }

    ServerNames.Entry owner(UUID id) {
        return names.find(id);
    }

    /** Only committed, unique server names are command targets. Provider names may collide. */
    public GameProfile assignedProfile(String name) {
        var owner = names.find(name);
        return owner == null ? null : new GameProfile(owner.id, owner.name);
    }

    /** Both the panel and the command adapter resolve a verified profile against the same ownership records. */
    GameProfile grantTarget(UUID id, String issuer, String original) {
        var owner = owner(id);
        String bound = bindings.issuer(id);
        if ((owner != null && !issuer.equals(owner.issuer)) || (bound != null && !issuer.equals(bound))) return null;
        return new GameProfile(id, owner == null ? original : owner.name);
    }

    String issuer(UUID id) {
        var entry = names.find(id);
        return entry == null ? null : entry.issuer;
    }

    boolean localOwner(LocalHost source, UUID id) {
        return host == source && "local".equals(issuer(id));
    }

    String previewNames() {
        int total = 0;
        int renamed = 0;
        for (ServerNames.Entry entry : names.entries()) {
            total++;
            if (!entry.original.equals(entry.name)) renamed++;
        }
        return "WA names: " + total + " assigned, " + renamed + " renamed.";
    }

    public void install(Channel channel, List<Connection> connections) {
        if (host != null) host.install(channel, connections);
    }

    @Override
    public void close() {
        if (commands != null) commands.close();
        if (bindings != null) bindings.close();
        if (host != null) host.close();
    }

    /** Only the vanilla authentication worker performs blocking provider I/O. */
    public GameProfile verify(String name, String serverId, InetAddress address) {
        if (!validName(name)) return null;
        String ip = address == null ? null : address.getHostAddress();
        Access current = access;
        var hit = sessions.verify(name, serverId, host == null ? null : host.verifier(ip),
            host == null ? null : host.sessionUrl, current.providers, ip);
        if (hit == null && !current.offline) return null;
        if (hit != null && (!validName(hit.profile.name) || !name.equalsIgnoreCase(hit.profile.name))) return null;
        if (lan != null && lan.ownerSession != null && ownerTexture == null) loadOwnerTexture();
        return hit == null ? new GuestProfile(name, current) : new GuestProfile(hit, current);
    }

    private void loadOwnerTexture() {
        var profile = sessions.profile(lan.ownerSession, lan.owner.getId(), lan.owner.getName());
        if (profile == null || !lan.owner.getId().equals(profile.id) || !lan.owner.getName().equals(profile.name)) return;
        for (var item : profile.properties) {
            if ("textures".equals(item.getName()) && item.getSignature() != null) {
                ownerTexture = new Property(item.getName(), item.getValue(), item.getSignature());
                break;
            }
        }
    }

    // Only a login worker may mint a guest. Vanilla singleplayer fallback profiles never qualify.
    private static final class GuestProfile extends GameProfile {
        private final String issuer;
        private final String sessionUrl;
        private final Access policy;

        GuestProfile(String name, Access policy) {
            super(UuidUtil.offlinePlayerUuid(name), name);
            this.policy = policy;
            issuer = "offline";
            sessionUrl = null;
        }

        GuestProfile(SessionVerifier.Verified hit, Access policy) {
            super(hit.profile.id, hit.profile.name);
            this.policy = policy;
            issuer = hit.issuer;
            sessionUrl = ProviderEndpoint.key(hit.sessionUrl);
            for (var item : hit.profile.properties) {
                getProperties().put(item.getName(), new Property(item.getName(), item.getValue(), item.getSignature()));
            }
        }
    }

    private static GuestProfile guest(GameProfile profile) {
        if (!(profile instanceof GuestProfile verified)) throw new IllegalStateException("This world requires a verified account from an allowed provider.");
        return verified;
    }

    public GameProfile assigned(GameProfile profile, ServerNames.Entry entry) {
        // World ownership stays "local" across host changes. Clients identify the provider by its current endpoint.
        return ServerProfile.assigned(profile, entry, guest(profile).sessionUrl);
    }

    public ServerNames.Reservation reserve(GameProfile profile) {
        var guest = guest(profile);
        if (lan != null) {
            if (guest.policy != access) throw new IllegalStateException("LAN access changed. Please reconnect.");
            if (lan.owner.getId().equals(guest.getId()) || lan.owner.getName().equalsIgnoreCase(guest.getName()))
                throw new IllegalStateException("That player is hosting the world.");
            if (names.find(guest.getId()) == null && !Files.notExists(lan.players.resolve(guest.getId() + ".dat")))
                throw new IllegalStateException("Existing player data has no LAN provider record.");
        }
        if (bindings != null) bindings.require(guest.getId(), guest.issuer);
        var reservation = names.reserve(guest.getId(), guest.issuer, guest.getName(), name ->
            scoreboard != null && (scoreboard.getPlayersTeam(name) != null || !scoreboard.getPlayerScores(name).isEmpty()));
        if (lan != null && lan.owner.getName().equalsIgnoreCase(reservation.entry.name)) {
            reservation.close();
            throw new IllegalStateException("That name is in use by the host.");
        }
        return reservation;
    }

    /** On the server thread, before the new guest receives the host's player info. */
    public void publishOwnerTexture() {
        var texture = ownerTexture;
        if (texture == null || lan == null) return;
        var properties = lan.owner.getProperties();
        if (properties.containsKey("textures")) return;
        properties.put("textures", texture);
        properties.put(ServerProfile.ISSUER, new Property(ServerProfile.ISSUER, lan.ownerSession));
    }
}
