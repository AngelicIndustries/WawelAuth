package industries.angelic.wawelauth.wawelserver;

import java.io.IOException;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.NetworkManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.management.ServerConfigurationManager;
import net.minecraft.server.network.NetHandlerHandshakeTCP;
import net.minecraft.server.network.NetHandlerLoginServer;

import com.google.common.collect.MapMaker;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;

import cpw.mods.fml.common.network.handshake.NetworkDispatcher;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.core.ServerPatches;
import industries.angelic.wawelauth.wawelcore.admission.AdmissionClient;
import industries.angelic.wawelauth.wawelcore.admission.AdmissionLink;
import industries.angelic.wawelauth.wawelserver.AdmissionWorkers.Result;
import io.netty.channel.Channel;
import io.netty.util.AttributeKey;

/** Experimental private backend. Direct WA authentication and forwarded admission are mutually exclusive. */
public final class ProxyBackend {

    public interface LoginGuard {
    }

    public interface Guard {
    }

    public interface PeerGuard {
    }

    public interface TickGuard {
    }

    private static final String DENIED = "Could not confirm your login with the proxy. Please reconnect.";
    private static final AttributeKey<Transfer> TRANSFER = new AttributeKey<>("wawelauth:transfer");
    // Forge asks the configuration manager for a dimension with no connection argument. Use identity, never UUID.
    private static final Map<GameProfile, Boolean> DIMENSIONS = new MapMaker().weakKeys()
        .makeMap();
    private static volatile ProxyBackend active;
    private final AdmissionClient authority;
    private final AdmissionLink network;
    private final AdmissionWorkers workers = new AdmissionWorkers(2, 32, System::nanoTime, TimeUnit.SECONDS.toNanos(5));

    private ProxyBackend(AdmissionClient authority, AdmissionLink network) {
        this.network = network;
        this.authority = authority;
    }

    static boolean configured(String enabled, String directory, String proxy) {
        if ("true".equalsIgnoreCase(enabled)) {
            if (directory == null || directory.trim()
                .isEmpty()) throw new IllegalStateException("Missing wawelauth.proxyAdmission directory");
            return true;
        }
        if ((enabled != null && !"false".equalsIgnoreCase(enabled)) || directory != null || proxy != null)
            throw new IllegalStateException("Incomplete proxy backend settings. Check wawelauth.proxyBackend");
        return false;
    }

    public static void start(MinecraftServer server, boolean direct) {
        String directory = System.getProperty("wawelauth.proxyAdmission");
        String proxy = System.getProperty("wawelauth.proxyAddress");
        boolean enabled = configured(System.getProperty("wawelauth.proxyBackend"), directory, proxy);
        if (enabled != ServerPatches.PROXY_BACKEND) throw new IllegalStateException("Proxy mode changed since startup");
        if (!enabled) return;
        if (direct || server.isServerInOnlineMode())
            throw new IllegalStateException("Proxy backend requires a separate server without direct auth");
        AdmissionLink network = new AdmissionLink(server.getHostname(), proxy);
        if (!Guard.class.isAssignableFrom(ServerConfigurationManager.class)
            || !PeerGuard.class.isAssignableFrom(NetHandlerHandshakeTCP.class)
            || !TickGuard.class.isAssignableFrom(NetworkManager.class)
            || !LoginGuard.class.isAssignableFrom(NetHandlerLoginServer.class))
            throw new IllegalStateException("Missing backend admission guard");
        try {
            active = new ProxyBackend(new AdmissionClient(Paths.get(directory), network), network);
        } catch (IOException | GeneralSecurityException failure) {
            throw new IllegalStateException("Cannot configure proxy admission", failure);
        }
        WawelAuth.LOG.info("[Backend] Ready for proxy admission");
    }

    /** Inspect the transport, before legacy forwarding replaces the apparent player address. */
    public static boolean accepts(Channel channel) {
        ProxyBackend backend = active;
        return backend != null && backend.network.accepts(channel.localAddress(), channel.remoteAddress());
    }

    public static void stop() {
        ProxyBackend previous = active;
        active = null;
        if (previous != null) previous.workers.close();
        DIMENSIONS.clear();
    }

    private static final class Transfer {

        final NetHandlerLoginServer login;
        final UUID attempt;
        final UUID id;
        final String name;
        volatile AdmissionWorkers.Check check;
        boolean inspected;
        boolean resuming;
        EntityPlayerMP player;
        NetHandlerPlayServer handler;
        ServerConfigurationManager manager;

        Transfer(NetHandlerLoginServer login, UUID attempt, GameProfile profile) {
            this.login = login;
            this.attempt = attempt;
            id = profile.getId();
            name = profile.getName();
        }

        boolean matches(GameProfile profile) {
            return id.equals(profile.getId()) && name.equals(profile.getName());
        }

        void cancel() {
            AdmissionWorkers.Check current = check;
            if (current != null) current.cancel();
        }
    }

    /** READY_TO_ACCEPT retries on every server tick. Leave the login handler in place while awaiting inspection. */
    public static boolean inspect(NetHandlerLoginServer login, NetworkManager connection, GameProfile profile) {
        if (!connection.isChannelOpen()) return false;
        ProxyBackend backend = active;
        Transfer current = connection.channel()
            .attr(TRANSFER)
            .get();
        if (current == null && backend != null) {
            UUID attempt = takeAttempt(profile);
            if (attempt != null) {
                Transfer transfer = new Transfer(login, attempt, profile);
                UUID id = transfer.id;
                String name = transfer.name;
                transfer.check = backend.workers
                    .submit(() -> backend.authority.existingOwner(attempt, id, name) ? Result.RETURNING : Result.NEW);
                connection.channel()
                    .attr(TRANSFER)
                    .set(transfer);
                connection.channel()
                    .closeFuture()
                    .addListener(future -> {
                        Transfer outstanding = connection.channel()
                            .attr(TRANSFER)
                            .getAndSet(null);
                        if (outstanding != null) outstanding.cancel();
                    });
                return false;
            }
        } else if (backend != null && current.login == login && !current.inspected && current.matches(profile)) {
            Result result = current.check.poll();
            if (result == Result.PENDING) return false;
            if (result == Result.NEW || result == Result.RETURNING) {
                current.inspected = true;
                if (result == Result.RETURNING) DIMENSIONS.put(profile, true);
                WawelAuth.LOG.info("[Backend] Inspected {} {}", current.name, result);
                return true;
            }
        }
        WawelAuth.LOG.info("[Backend] Refused before player data");
        login.func_147322_a(DENIED);
        return false;
    }

    public static boolean readDimension(GameProfile profile) {
        boolean known = DIMENSIONS.remove(profile) != null;
        WawelAuth.LOG.info("[Backend] Dimension {} {}", profile.getName(), known ? "read" : "skipped");
        return known;
    }

    /** Forge has now processed REGISTER. Suspend play until the durable commit has been acknowledged. */
    public static boolean admit(ServerConfigurationManager manager, NetworkManager connection, EntityPlayerMP player,
        NetHandlerPlayServer handler) {
        Transfer transfer = connection.channel()
            .attr(TRANSFER)
            .get();
        ProxyBackend backend = active;
        if (transfer != null && transfer.inspected
            && backend != null
            && connection.isChannelOpen()
            && transfer.matches(player.getGameProfile())) {
            if (transfer.resuming && transfer.player == player
                && transfer.handler == handler
                && transfer.manager == manager) {
                connection.channel()
                    .attr(TRANSFER)
                    .set(null);
                WawelAuth.LOG.info("[Backend] Admitted {} (proxy confirmed)", transfer.name);
                return true;
            }
            if (transfer.player == null) {
                // Restore the login handler so a disconnect cannot save a partially constructed player.
                connection.setNetHandler(transfer.login);
                transfer.player = player;
                transfer.handler = handler;
                transfer.manager = manager;
                UUID attempt = transfer.attempt;
                UUID id = transfer.id;
                String name = transfer.name;
                boolean capable = AssignedNameSupport.supported(connection.channel());
                transfer.check = backend.workers.submit(
                    () -> backend.authority.confirm(attempt, id, name, capable) ? Result.ADMITTED : Result.REFUSED);
                return false;
            }
        }
        refuse(connection, transfer);
        return false;
    }

    public static boolean waiting(NetworkManager connection) {
        Transfer transfer = connection.channel()
            .attr(TRANSFER)
            .get();
        if (transfer == null || transfer.player == null) return false;
        Result result = transfer.check.poll();
        if (result == Result.PENDING) return true;
        if (result != Result.ADMITTED || !connection.isChannelOpen() || connection.getNetHandler() != transfer.login) {
            refuse(connection, transfer);
            return true;
        }
        transfer.resuming = true;
        connection.setNetHandler(transfer.handler);
        transfer.manager.initializeConnectionToPlayer(connection, transfer.player, transfer.handler);
        return true;
    }

    private static void refuse(NetworkManager connection, Transfer transfer) {
        if (transfer != null) {
            transfer.cancel();
            connection.setNetHandler(transfer.login);
        }
        connection.channel()
            .attr(TRANSFER)
            .set(null);
        WawelAuth.LOG.info("[Backend] Refused before player data");
        NetworkDispatcher.get(connection)
            .rejectHandshake(DENIED);
    }

    static UUID takeAttempt(GameProfile profile) {
        Collection<Property> properties = profile.getProperties()
            .removeAll(AdmissionClient.PROPERTY);
        if (properties.size() != 1 || profile.getId() == null || profile.getName() == null) return null;
        String value = properties.iterator()
            .next()
            .getValue();
        if (value == null) return null;
        try {
            UUID attempt = UUID.fromString(value);
            return attempt.toString()
                .equals(value) ? attempt : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }
}
