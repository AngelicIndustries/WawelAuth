package industries.angelic.wawelauth.mc1201;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.google.common.net.InetAddresses;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import industries.angelic.wawelauth.wawelserver.AdmissionWorkers.Result;
import industries.angelic.wawelauth.wawelserver.AdmissionWorkers;
import industries.angelic.wawelauth.wawelserver.BackendAdmission;
import industries.angelic.wawelauth.wawelserver.ForwardedProfile;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.login.ClientboundCustomQueryPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;

/** Velocity authenticates the profile. WA separately confirms ownership with the network directory. */
public final class VelocityBackend implements AutoCloseable {
    public interface Address {
        void wawelauth$address(InetSocketAddress address);
    }

    public static final int QUERY = 0x574101;
    private static final ResourceLocation CHANNEL = new ResourceLocation("velocity", "player_info");
    private static final Component DENIED = Component.literal("Could not confirm your login with the proxy. Please reconnect.");
    private final BackendAdmission admission;
    private final SecretKeySpec key;
    private final MinecraftServer server;
    private final Path world;

    static VelocityBackend open(MinecraftServer server, Path config, Path world) throws IOException {
        String directory = System.getProperty("wawelauth.proxyAdmission");
        String proxy = System.getProperty("wawelauth.proxyAddress");
        Path marker = world.resolve("data/wawelauth-velocity");
        if (!BackendAdmission.configured(System.getProperty("wawelauth.proxyBackend"), directory, proxy)) {
            if (!Files.notExists(marker)) throw new IOException("This world requires WA proxy admission");
            return null;
        }
        if (server.usesAuthentication() || !Files.notExists(config) || LocalHost.settings(config.resolveSibling("server.json")) != null
            || !Files.notExists(world.resolve("data/wawelauth-names.json")) || !Files.notExists(world.resolve(WorldReview.PATH))) {
            throw new IOException("Use an isolated offline Velocity backend without direct WA authentication or a local name directory");
        }
        Path bundle = Path.of(directory);
        String secret = Files.readString(bundle.resolve("forwarding.secret")).strip();
        if (secret.isEmpty() || secret.contains("\n") || secret.contains("\r"))
            throw new IOException("Expected one Velocity forwarding secret");
        VelocityBackend backend = new VelocityBackend(server, world, bundle, proxy, secret);
        Files.createDirectories(marker.getParent());
        if (Files.notExists(marker)) Files.createFile(marker);
        return backend;
    }

    private VelocityBackend(MinecraftServer server, Path world, Path bundle, String proxy, String secret) {
        this.server = server;
        this.world = world;
        key = new SecretKeySpec(secret.getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA256");
        admission = new BackendAdmission(bundle, server.getLocalIp(), proxy);
    }

    public boolean accepts(Channel channel) {
        return admission.accepts(channel.localAddress(), channel.remoteAddress());
    }

    @Override public void close() {
        admission.close();
    }

    record Forwarded(InetAddress address, GameProfile profile, UUID attempt) {}

    static Forwarded decode(FriendlyByteBuf data, SecretKeySpec key) throws GeneralSecurityException {
        if (data == null || data.readableBytes() <= 32) return null;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(key);
        byte[] signature = new byte[32];
        data.readBytes(signature);
        mac.update(data.nioBuffer());
        if (!MessageDigest.isEqual(signature, mac.doFinal()) || data.readVarInt() != 1) return null;
        InetAddress address = InetAddresses.forString(data.readUtf(45));
        GameProfile profile = data.readGameProfile();
        UUID attempt = ForwardedProfile.takeAttempt(profile);
        if (attempt == null || !LoginDirectory.validName(profile.getName()) || data.isReadable()) return null;
        return new Forwarded(address, profile, attempt);
    }

    /** One login listener, one query. READY_TO_ACCEPT retries on the server thread until acknowledged. */
    public final class Login {
        private final Connection connection;
        private final String name;
        private volatile Forwarded forwarded;
        private volatile boolean answered;
        private AdmissionWorkers.Check check;
        private boolean confirming;

        public Login(Connection connection, String name) {
            this.connection = connection;
            this.name = name;
        }

        public void request() {
            connection.send(new ClientboundCustomQueryPacket(QUERY, CHANNEL, new FriendlyByteBuf(Unpooled.buffer(1)).writeVarInt(1)));
        }

        public void reply(FriendlyByteBuf data) {
            if (answered) return;
            try {
                forwarded = decode(data, key);
            } catch (RuntimeException | GeneralSecurityException invalid) {
                // Missing, malformed and unauthenticated responses all refuse the login.
            }
            answered = true;
        }

        private void pending(AdmissionWorkers.Check operation) {
            check = operation;
            ServerRuntime.channel(connection).closeFuture().addListener(future -> operation.cancel());
        }

        public boolean ready(ServerLoginPacketListenerImpl login) {
            if (!answered || !connection.isConnected()) return false;
            Forwarded transfer = forwarded;
            if (transfer == null || !name.equals(transfer.profile.getName()) || !accepts(ServerRuntime.channel(connection))) {
                login.disconnect(DENIED);
                return false;
            }
            GameProfile profile = transfer.profile;
            UUID id = profile.getId();
            if (check == null) {
                pending(admission.inspect(transfer.attempt, id, name));
                return false;
            }
            Result result = check.poll();
            if (result == Result.PENDING) return false;
            if (!confirming && (result == Result.NEW || result == Result.RETURNING)) {
                if (result == Result.NEW && existingData(id, name)) {
                    login.disconnect(Component.literal("Existing player data needs a reviewed proxy owner."));
                    return false;
                }
                var address = new InetSocketAddress(transfer.address, ((InetSocketAddress) connection.getRemoteAddress()).getPort());
                // Check bans, whitelist and capacity before requesting a durable name. Vanilla rechecks on resume.
                var refusal = server.getPlayerList().canPlayerLogin(address, profile);
                if (refusal != null) {
                    login.disconnect(refusal);
                    return false;
                }
                ((Address) connection).wawelauth$address(address);
                confirming = true;
                pending(admission.confirm(transfer.attempt, id, name, ServerRuntime.assignedNames(connection)));
                return false;
            }
            if (confirming && result == Result.ADMITTED) {
                login.gameProfile = profile;
                LogUtils.getLogger().info("[Backend] Admitted {} (proxy confirmed)", name);
                return true;
            }
            login.disconnect(DENIED);
            return false;
        }
    }

    private boolean existingData(UUID id, String name) {
        var board = server.getScoreboard();
        return !Files.notExists(world.resolve("playerdata/" + id + ".dat"))
            || !Files.notExists(world.resolve("playerdata/" + id + ".dat_old"))
            || !Files.notExists(world.resolve("stats/" + id + ".json"))
            || !Files.notExists(world.resolve("advancements/" + id + ".json"))
            || board.getPlayersTeam(name) != null || !board.getPlayerScores(name).isEmpty();
    }
}
