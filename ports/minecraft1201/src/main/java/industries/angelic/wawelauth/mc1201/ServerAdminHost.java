package industries.angelic.wawelauth.mc1201;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

import com.mojang.authlib.GameProfile;
import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.data.ProviderAwareUserListType;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase;
import industries.angelic.wawelauth.wawelnet.NetException;
import industries.angelic.wawelauth.wawelserver.AdminHost;
import industries.angelic.wawelauth.wawelserver.LocalAuthService;
import industries.angelic.wawelauth.wawelserver.ProviderLookup;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.server.players.UserWhiteListEntry;

import static industries.angelic.wawelauth.wawelcore.data.ProviderAwareUserListType.OPS;

public record ServerAdminHost(MinecraftServer server, File configDir, String version, LocalHost host,
                      LocalAuthService service, SqliteDatabase database, List<FallbackServer> providers)
    implements AdminHost {
    public interface SavedEntry {
        Object wawelauth$profile();
    }

    @Override public File serverFile(String name) { return server.getFile(name); }
    @Override public void invalidate(UUID id) { host.invalidate(id); }
    @Override public boolean onServerThread() { return server.isSameThread(); }
    @Override public void schedule(Runnable task) { server.execute(task); }
    @Override public void transaction(Runnable task) { database.runInTransaction(task); }
    @Override public boolean whitelistEnabled() { return server.getPlayerList().isUsingWhitelist(); }
    @Override public void whitelistEnabled(boolean enabled) { server.getPlayerList().setUsingWhiteList(enabled); }

    @Override
    public int kick(LinkedHashSet<UUID> ids, LinkedHashSet<String> names, String reason) {
        int count = 0;
        for (var player : List.copyOf(server.getPlayerList().getPlayers())) {
            if (ids.contains(player.getUUID()) && directory().localOwner(host, player.getUUID())) {
                player.connection.disconnect(Component.literal(reason));
                count++;
            }
        }
        return count;
    }

    private static LoginDirectory directory() {
        var directory = ServerRuntime.directory();
        if (directory == null) throw NetException.serviceUnavailable("World is not running.");
        return directory;
    }

    private String issuer(String key) {
        if ("local".equals(key)) return "local";
        for (var provider : providers) {
            if (key.equals(provider.getName())) return provider.getSessionServerUrl();
        }
        throw NetException.illegalArgument("Unknown provider.");
    }

    private String provider(UUID id) {
        String issuer = directory().issuer(id);
        if (issuer == null) issuer = host.access.issuer(id);
        if (issuer == null || "local".equals(issuer)) return issuer;
        for (var provider : providers) {
            if (issuer.equals(provider.getSessionServerUrl())) return provider.getName();
        }
        return issuer;
    }

    @Override
    public Profile resolve(String username, String key, FallbackServer fallback) {
        if (!LoginDirectory.validName(username)) return null;
        Profile profile;
        if (fallback == null) profile = service.localProfile(username);
        else {
            try {
                var result = ProviderLookup.resolve(username, fallback);
                if (result == null) return null;
                profile = new Profile(result.getId(), result.getName(), key);
            } catch (IOException e) {
                throw NetException.serviceUnavailable("Could not check the provider.");
            }
        }
        return profile == null ? null : checked(profile);
    }

    private Profile checked(Profile profile) {
        var target = directory().grantTarget(profile.id, issuer(profile.provider), profile.name);
        if (target == null) throw NetException.illegalArgument("UUID already belongs to a different provider.");
        return new Profile(target.getId(), target.getName(), profile.provider);
    }

    @Override
    public void checkNewUuid(UUID id) {
        if (directory().owner(id) != null || host.access.issuer(id) != null)
            throw NetException.illegalArgument("UUID already has a world assignment or a permission binding.");
    }

    static List<GameProfile> savedProfiles(PlayerList players, ProviderAwareUserListType type) {
        var list = switch (type) {
            case OPS -> players.getOps().getEntries();
            case WHITELIST -> players.getWhiteList().getEntries();
            case BANS -> players.getBans().getEntries();
            default -> throw new IllegalArgumentException("Unsupported player list");
        };
        var profiles = new ArrayList<GameProfile>();
        for (var entry : list) {
            GameProfile profile = (GameProfile) ((SavedEntry) entry).wawelauth$profile();
            if (profile != null) profiles.add(profile);
        }
        return profiles;
    }

    @Override
    public List<Profile> entries(ProviderAwareUserListType type) {
        var rows = new ArrayList<Profile>();
        for (var profile : savedProfiles(server.getPlayerList(), type)) {
            rows.add(new Profile(profile.getId(), profile.getName(), provider(profile.getId())));
        }
        return rows;
    }

    @Override
    public void add(ProviderAwareUserListType type, Profile requested) {
        Profile profile = checked(requested);
        var target = new GameProfile(profile.id, profile.name);
        var players = server.getPlayerList();
        host.access.bind(type, profile.id, issuer(profile.provider));
        if (type == OPS) players.op(target);
        else players.getWhiteList().add(new UserWhiteListEntry(target));
    }

    @Override
    public void remove(ProviderAwareUserListType type, Profile profile) {
        var target = new GameProfile(profile.id, profile.name);
        var players = server.getPlayerList();
        if (type == OPS) players.deop(target);
        else players.getWhiteList().remove(target);
        host.access.remove(type, profile.id);
    }
}
