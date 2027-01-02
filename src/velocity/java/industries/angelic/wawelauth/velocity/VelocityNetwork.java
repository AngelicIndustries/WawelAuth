package industries.angelic.wawelauth.velocity;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.messages.LegacyChannelIdentifier;
import com.velocitypowered.api.proxy.server.ServerInfo;
import com.velocitypowered.api.util.GameProfile;

import industries.angelic.wawelauth.wawelcore.admission.AdmissionClient;
import industries.angelic.wawelauth.wawelcore.admission.AdmissionServer;
import industries.angelic.wawelauth.wawelcore.identity.ProxyRoster;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames;
import industries.angelic.wawelauth.wawelcore.ping.PlayerProviderSyncPayload;
import industries.angelic.wawelauth.wawelcore.ping.WawelCapabilitySyncPayload;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteServerNames;

/** The connection owns a reservation across backend changes. Publish only after a confirmed switch. */
final class VelocityNetwork implements AdmissionServer.Authority, AutoCloseable {

    private record Route(UUID attempt, String destination) {}

    private static final LegacyChannelIdentifier CAPS = new LegacyChannelIdentifier(WawelCapabilitySyncPayload.CHANNEL);
    private static final LegacyChannelIdentifier PLAYERS = new LegacyChannelIdentifier(
        PlayerProviderSyncPayload.CHANNEL);
    private static final int PAYLOAD_LIMIT = 32767;

    private final Map<Player, Route> routes = new IdentityHashMap<>();
    private final byte[] capabilities;
    private final SqliteDatabase database;
    final ProxyRoster<Player> roster;

    VelocityNetwork(Path directory, VelocitySettings settings) throws IOException {
        capabilities = WawelCapabilitySyncPayload.encode(settings, null, false);
        if (capabilities.length > PAYLOAD_LIMIT)
            throw new IOException("Provider announcement exceeds the 1.7.10 limit");
        database = new SqliteDatabase(
            directory.resolve("names.db")
                .toFile());
        try {
            database.initialize();
            ServerNames names = new ServerNames(
                new SqliteServerNames(database),
                false,
                ServerNames.storageRules(settings.enderStorage(), settings.galacticraft()));
            roster = ProxyRoster.guarded(names);
        } catch (RuntimeException error) {
            database.close();
            throw error;
        }
    }

    @Override
    public boolean existingOwner(UUID attempt, String backend, UUID id, String name) {
        return roster.inspect(attempt, backend, id, name);
    }

    @Override
    public void commit(UUID attempt, String backend, UUID id, String name, boolean assignedNames) {
        roster.admit(attempt, backend, id, name, assignedNames);
    }

    synchronized void begin(Player player, ServerInfo target) {
        String destination = target.getName();
        UUID attempt = roster.begin(player, destination);
        routes.put(player, new Route(attempt, destination));
        var properties = new ArrayList<>(player.getGameProfileProperties());
        properties.removeIf(property -> AdmissionClient.PROPERTY.equals(property.getName()));
        properties.add(new GameProfile.Property(AdmissionClient.PROPERTY, attempt.toString(), ""));
        player.setGameProfileProperties(properties);
    }

    synchronized void cancel(Player player, String destination) {
        Route route = routes.get(player);
        if (route != null && route.destination.equals(destination)) {
            roster.cancel(player, route.attempt);
            routes.remove(player);
        }
    }

    synchronized void connected(Player player, String destination) {
        Route route = routes.remove(player);
        if (route == null || !route.destination.equals(destination))
            throw new IllegalStateException("Unexpected backend");
        String previous = roster.backendOf(player);
        roster.connected(player, destination, route.attempt);
        if (!destination.equals(previous)) refresh(previous);
        refresh(destination);
    }

    synchronized void disconnect(Player player) {
        routes.remove(player);
        String previous = roster.backendOf(player);
        roster.disconnect(player);
        refresh(previous);
    }

    private void refresh(String backend) {
        if (backend == null) return;
        var snapshot = roster.snapshot(backend);
        if (snapshot.viewers.isEmpty()) return;
        List<byte[]> packets = new ArrayList<>();
        byte[] full = PlayerProviderSyncPayload.encode(snapshot.providers);
        if (full.length <= PAYLOAD_LIMIT) packets.add(full);
        else snapshot.providers.forEach((id, url) -> packets.add(PlayerProviderSyncPayload.encodeSingle(id, url)));
        for (Player viewer : snapshot.viewers) {
            if (!viewer.isActive() || viewer.getProtocolVersion() != ProtocolVersion.MINECRAFT_1_7_6) continue;
            viewer.sendPluginMessage(CAPS, capabilities);
            for (byte[] packet : packets) viewer.sendPluginMessage(PLAYERS, packet);
        }
    }

    @Override
    public synchronized void close() {
        routes.clear();
        database.close();
    }
}
