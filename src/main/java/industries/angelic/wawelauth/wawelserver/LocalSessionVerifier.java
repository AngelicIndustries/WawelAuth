package industries.angelic.wawelauth.wawelserver;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.INetHandler;
import net.minecraft.network.NetworkManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.management.ServerConfigurationManager;
import net.minecraft.util.ChatComponentText;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.exceptions.AuthenticationUnavailableException;
import com.mojang.authlib.minecraft.MinecraftSessionService;

import cpw.mods.fml.common.network.handshake.NetworkDispatcher;
import industries.angelic.wawelauth.Config;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.wawelcore.config.ServerConfig;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames;
import industries.angelic.wawelauth.wawelcore.session.SessionVerifier;
import industries.angelic.wawelauth.wawelcore.util.StringUtil;
import io.netty.util.AttributeKey;

/**
 * Server-side login verification. Queries local hasJoined endpoint first
 * when WawelAuth server module is enabled.
 */
public final class LocalSessionVerifier {

    private static final ThreadLocal<String> DISCONNECT_REASON = new ThreadLocal<String>();

    /** Player UUID -> session server URL of their auth provider. Set during hasJoined. */
    private static final ConcurrentHashMap<UUID, String> playerProviderSessionUrls = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<UUID, String> playerProviderNames = new ConcurrentHashMap<>();

    private LocalSessionVerifier() {}

    public static GameProfile hasJoinedServer(GameProfile user, String serverId, MinecraftSessionService vanillaService,
        NetworkManager connection) throws AuthenticationUnavailableException {
        clearDisconnectReason();
        if (user == null || user.getName() == null
            || user.getName()
                .isEmpty()
            || serverId == null
            || serverId.isEmpty()) {
            return null;
        }
        ServerNames names = WawelServer.names();
        if (names == null && isUsernameAlreadyOnline(user.getName())) {
            setDisconnectReason("A player with that username is already online.");
            WawelAuth.LOG.warn("Rejecting login for '{}' because that username is already online", user.getName());
            return null;
        }

        ServerConfig config = Config.server();
        if (config == null || !config.isWawelAuthEnabled()) {
            return vanillaService.hasJoinedServer(user, serverId);
        }

        WawelServer server = config.isLocalAuthEnabled() ? WawelServer.instance() : null;
        if (server == null && config.isLocalAuthEnabled()) {
            WawelAuth.LOG.warn("WawelAuth local auth is enabled but server module is not running");
        }
        SessionVerifier.Verified hit = MinecraftProfiles.SESSIONS.verify(
            user.getName(),
            serverId,
            server == null ? null : (name, hash) -> server.consumeLocalHasJoinedProfile(name, hash, null),
            server == null ? null : resolveLocalSessionServerUrl(),
            config.getFallbackServers());
        if (hit == null) return null;
        return verified(names, connection, user.getName(), hit);
    }

    private static final AttributeKey<Pending> PENDING = new AttributeKey<>("wawelauth:pendingName");

    private static final class Pending {

        final ServerNames.Reservation reservation;
        final INetHandler loginHandler;
        final String clientName;
        final String url;
        final String provider;

        Pending(ServerNames.Reservation reservation, INetHandler loginHandler, String clientName, String url,
            String provider) {
            this.reservation = reservation;
            this.loginHandler = loginHandler;
            this.clientName = clientName;
            this.url = url;
            this.provider = provider;
        }
    }

    private static GameProfile verified(ServerNames names, NetworkManager connection, String clientName,
        SessionVerifier.Verified hit) {
        GameProfile profile = MinecraftProfiles.toGameProfile(hit.profile);
        if (names == null) {
            publish(profile.getId(), hit.sessionUrl, hit.providerName);
            return profile;
        }
        ServerNames.Reservation reservation;
        try {
            reservation = names.reserve(profile.getId(), hit.issuer, profile.getName());
        } catch (IllegalArgumentException | IllegalStateException rejected) {
            setDisconnectReason(rejected.getMessage());
            return null;
        }
        // A login veto, timeout or failed FML handshake closes the channel without admitting the player.
        connection.channel()
            .attr(PENDING)
            .set(new Pending(reservation, connection.getNetHandler(), clientName, hit.sessionUrl, hit.providerName));
        connection.channel()
            .closeFuture()
            .addListener(done -> reservation.cancel());
        if (profile.getName()
            .equals(reservation.entry.name)) return profile;
        GameProfile assigned = new GameProfile(profile.getId(), reservation.entry.name);
        assigned.getProperties()
            .putAll(profile.getProperties());
        return assigned;
    }

    /** Called after the platform's admission checks, before loading player data or publishing the profile. */
    public static boolean admit(NetworkManager connection, GameProfile profile) {
        if (WawelServer.names() == null) return true;
        Pending pending = connection.channel()
            .attr(PENDING)
            .getAndSet(null);
        if (pending != null && connection.isChannelOpen()
            && pending.reservation.entry.id.equals(profile.getId())
            && pending.reservation.entry.name.equals(profile.getName())) {
            String refusal = AssignedNameSupport.refusal(connection.channel(), pending.clientName, profile.getName());
            if (refusal != null) {
                // FML already installed a play handler. Its logout would broadcast a leave and save an empty player.
                connection.setNetHandler(pending.loginHandler);
                pending.reservation.cancel();
                WawelAuth.LOG.info("Refusing login for '{}'. {}", pending.clientName, refusal);
                NetworkDispatcher.get(connection)
                    .rejectHandshake(refusal);
                return false;
            }
            try {
                pending.reservation.admit();
                publish(profile.getId(), pending.url, pending.provider);
                return true;
            } catch (RuntimeException e) {
                WawelAuth.LOG.error("Unable to save the player's server name", e);
            }
        }
        connection.closeChannel(new ChatComponentText("Could not confirm the server name. Please reconnect."));
        return false;
    }

    private static void publish(UUID id, String url, String provider) {
        if (id == null) return;
        if (url != null) playerProviderSessionUrls.put(id, url);
        if (provider != null) playerProviderNames.put(id, provider);
    }

    public static String consumeDisconnectReason(String defaultReason) {
        String reason = StringUtil.trimToNull(DISCONNECT_REASON.get());
        DISCONNECT_REASON.remove();
        return reason == null ? defaultReason : reason;
    }

    private static void setDisconnectReason(String reason) {
        String normalized = StringUtil.trimToNull(reason);
        if (normalized == null) {
            DISCONNECT_REASON.remove();
        } else {
            DISCONNECT_REASON.set(normalized);
        }
    }

    private static void clearDisconnectReason() {
        DISCONNECT_REASON.remove();
    }

    private static boolean isUsernameAlreadyOnline(String username) {
        String normalizedTarget = StringUtil.trimToNull(username);
        if (normalizedTarget == null) return false;

        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) return false;

        ServerConfigurationManager configManager = server.getConfigurationManager();
        if (configManager == null) return false;

        for (Object rawPlayer : configManager.playerEntityList) {
            if (!(rawPlayer instanceof EntityPlayerMP)) {
                continue;
            }
            EntityPlayerMP player = (EntityPlayerMP) rawPlayer;
            GameProfile profile = player.getGameProfile();
            String onlineName = profile == null ? StringUtil.trimToNull(player.getCommandSenderName())
                : StringUtil.trimToNull(profile.getName());
            if (onlineName != null && onlineName.equalsIgnoreCase(normalizedTarget)) {
                return true;
            }
        }

        return false;
    }

    // =========================================================================
    // Per-player provider tracking
    // =========================================================================

    /** Session server URL of the player's auth provider, or null. */
    public static String getPlayerProviderSessionUrl(UUID playerUuid) {
        return playerUuid == null ? null : playerProviderSessionUrls.get(playerUuid);
    }

    public static String getPlayerProviderName(UUID playerUuid) {
        return playerUuid == null ? null : playerProviderNames.get(playerUuid);
    }

    /**
     * Get all tracked player-provider associations.
     */
    public static Map<UUID, String> getAllPlayerProviderSessionUrls() {
        return new HashMap<>(playerProviderSessionUrls);
    }

    /** Remove tracking for a player (on disconnect). */
    public static void clearPlayer(UUID playerUuid) {
        if (playerUuid != null) {
            ServerNames names = WawelServer.names();
            if (names != null) names.logout(playerUuid);
            playerProviderSessionUrls.remove(playerUuid);
            playerProviderNames.remove(playerUuid);
        }
    }

    static String resolveLocalSessionServerUrl() {
        String apiRoot = ApiUrlUtil.resolveLocalApiRoot();
        return apiRoot != null ? apiRoot + "/sessionserver" : null;
    }
}
