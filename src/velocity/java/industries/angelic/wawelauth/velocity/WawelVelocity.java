package industries.angelic.wawelauth.velocity;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import net.kyori.adventure.text.Component;

import org.slf4j.Logger;

import com.google.common.collect.MapMaker;
import com.google.inject.Inject;
import com.velocitypowered.api.event.ResultedEvent.ComponentResult;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.LoginEvent;
import com.velocitypowered.api.event.connection.PreLoginEvent;
import com.velocitypowered.api.event.player.GameProfileRequestEvent;
import com.velocitypowered.api.event.player.KickedFromServerEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.event.player.ServerPreConnectEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyPingEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.InboundConnection;
import com.velocitypowered.api.proxy.LoginPhaseConnection;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import com.velocitypowered.api.proxy.server.ServerInfo;
import com.velocitypowered.api.scheduler.ScheduledTask;
import com.velocitypowered.api.util.GameProfile;

import industries.angelic.wawelauth.wawelcore.admission.AdmissionServer;

/** Standalone Velocity adapter for a single admission authority and dedicated WA backends. */
public final class WawelVelocity {

    private static final Component REFUSED = Component
        .text("Wawel Auth could not confirm this login. Please reconnect.");
    private final Map<InboundConnection, Boolean> negotiated = new MapMaker().weakKeys()
        .makeMap();
    private final ProxyServer proxy;
    private final Logger log;
    private final Path directory;
    private VelocityNetwork network;
    private VelocityPing ping;
    private AdmissionServer admission;
    private VelocitySessions sessions;
    private ScheduledTask cleanup;
    private volatile boolean ready;

    @Inject
    public WawelVelocity(ProxyServer proxy, Logger log, @DataDirectory Path directory) {
        this.proxy = proxy;
        this.log = log;
        this.directory = directory;
    }

    @Subscribe
    public void start(ProxyInitializeEvent event) {
        try {
            if (!proxy.getConfiguration()
                .isOnlineMode()) throw new IOException("Velocity online-mode must be true");
            String endpoint = System.getProperty("mojang.sessionserver");
            VelocitySessions.localPort(endpoint);
            VelocitySettings settings = VelocitySettings.load(directory);
            ping = new VelocityPing(settings);
            network = new VelocityNetwork(directory, settings);
            admission = new AdmissionServer(
                directory.resolve("admission"),
                settings.bind(),
                network,
                error -> log.warn(
                    "Backend admission refused ({})",
                    error.getClass()
                        .getSimpleName()));
            if (proxy.getAllServers()
                .isEmpty()) throw new IOException("No backends registered");
            for (var server : proxy.getAllServers()) {
                if (!allowed(server.getServerInfo())) throw new IOException(
                    "Missing admission peer for " + server.getServerInfo()
                        .getName());
            }
            sessions = new VelocitySessions(settings, network.roster, endpoint);
            cleanup = proxy.getScheduler()
                .buildTask(this, sessions::expire)
                .repeat(1, TimeUnit.SECONDS)
                .schedule();
            ready = true;
            log.info(
                "Wawel Auth ready with {} providers and {} backends",
                settings.fallbackServers()
                    .size(),
                proxy.getAllServers()
                    .size());
        } catch (Exception failure) {
            stop();
            log.error("Wawel Auth cannot start. Check velocity.json, proxy settings and admission files.", failure);
            proxy.shutdown(REFUSED);
        }
    }

    @Subscribe
    public void ping(ProxyPingEvent event) {
        if (ready && event.getResult()
            .isAllowed()) ping.attach(event.getConnection());
    }

    private boolean allowed(ServerInfo server) {
        return admission.acceptsDestination(
            server.getName(),
            server.getAddress()
                .getHostString());
    }

    @Subscribe
    public void negotiate(PreLoginEvent event) {
        if (!ready || !(event.getConnection() instanceof LoginPhaseConnection connection)
            || connection.getProtocolVersion() != ProtocolVersion.MINECRAFT_1_20) return;
        connection.sendLoginPluginMessage(
            MinecraftChannelIdentifier.from(VelocitySessions.NAMES),
            new byte[] { 1 },
            response -> {
                if (response != null && response.length == 1 && response[0] == 1) negotiated.put(connection, true);
            });
    }

    // Velocity swaps the inbound handle for a Player after this event. Carry the reply only until LoginEvent.
    @Subscribe
    public void profile(GameProfileRequestEvent event) {
        if (negotiated.remove(event.getConnection()) != null) {
            event.setGameProfile(
                event.getGameProfile()
                    .addProperty(new GameProfile.Property(VelocitySessions.NAMES, "1", "")));
        }
    }

    @Subscribe(priority = Short.MIN_VALUE)
    public void login(LoginEvent event) {
        Player player = event.getPlayer();
        String hash = event.getServerIdHash();
        if (!event.getResult()
            .isAllowed()) {
            if (ready && hash != null) sessions.discard(hash);
            return;
        }
        if (ready && player.isOnlineMode() && hash != null && player.isActive()) {
            try {
                if (!sessions.login(hash, player)) {
                    network.disconnect(player);
                    event.setResult(
                        ComponentResult.denied(
                            Component.text(
                                "Your server name is " + player.getUsername()
                                    + ". This client needs assigned-name support to join.")));
                    return;
                }
                if (!player.isActive()) network.disconnect(player);
                else return;
            } catch (IllegalStateException rejected) {
                log.warn("No matching verified login for this connection");
            }
        }
        event.setResult(ComponentResult.denied(REFUSED));
    }

    @Subscribe(priority = Short.MIN_VALUE)
    public void route(ServerPreConnectEvent event) {
        var target = event.getResult()
            .getServer();
        if (target.isEmpty()) return;
        ServerInfo info = target.get()
            .getServerInfo();
        try {
            if (ready && allowed(info)) {
                network.begin(event.getPlayer(), info);
                return;
            }
        } catch (IllegalStateException rejected) {
            log.warn("Refused an unverified transfer to {}", info.getName());
        }
        event.setResult(ServerPreConnectEvent.ServerResult.denied());
    }

    @Subscribe
    public void kicked(KickedFromServerEvent event) {
        if (ready && event.kickedDuringServerConnect()) {
            network.cancel(
                event.getPlayer(),
                event.getServer()
                    .getServerInfo()
                    .getName());
        }
    }

    @Subscribe
    public void connected(ServerPostConnectEvent event) {
        Player player = event.getPlayer();
        try {
            if (ready && player.isActive()) {
                var server = player.getCurrentServer()
                    .orElseThrow()
                    .getServer()
                    .getServerInfo();
                if (allowed(server)) {
                    network.connected(player, server.getName());
                    return;
                }
            }
        } catch (RuntimeException rejected) {
            log.warn("Unconfirmed backend connection", rejected);
        }
        player.disconnect(REFUSED);
    }

    @Subscribe
    public void disconnect(DisconnectEvent event) {
        if (ready) network.disconnect(event.getPlayer());
    }

    @Subscribe
    public void shutdown(ProxyShutdownEvent event) {
        stop();
    }

    private void stop() {
        ready = false;
        if (cleanup != null) cleanup.cancel();
        if (sessions != null) sessions.close();
        if (admission != null) admission.close();
        if (network != null) network.close();
    }
}
