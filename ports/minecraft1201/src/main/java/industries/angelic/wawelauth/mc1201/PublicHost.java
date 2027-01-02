package industries.angelic.wawelauth.mc1201;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelserver.LocalAuthService;
import industries.angelic.wawelauth.wawelserver.ProfileSkins;
import industries.angelic.wawelauth.wawelserver.PublicPageService;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;

/** Only read player state on the game thread. File and image work stays on the web worker. */
record PublicHost(MinecraftServer server, File configDir, String version, LocalAuthService service,
                  List<FallbackServer> providers) implements PublicPageService.Host {
    @Override public String minecraftVersion() { return server.getServerVersion(); }
    // Fabric opens the game port before vanilla initializes the player list.
    @Override public String resolveMotd() {
        return server.getPlayerList() == null && server instanceof DedicatedServer dedicated
            ? dedicated.getProperties().motd : server.getMotd();
    }

    @Override public Integer resolveMaxPlayers() {
        return server.getPlayerList() == null && server instanceof DedicatedServer dedicated
            ? dedicated.getProperties().maxPlayers : server.getMaxPlayers();
    }

    @Override public boolean isDynmapInstalled() { return false; }
    @Override public File resolveServerDirectoryFile(String name) { return server.getFile(name); }

    @Override
    public List<Map<String, Object>> resolveInstalledMods() {
        var rows = new ArrayList<Map<String, Object>>();
        ServerPlatform.mods((name, version, filename) -> {
            var row = new LinkedHashMap<String, Object>();
            row.put("name", name);
            row.put("version", version);
            row.put("filename", filename);
            rows.add(row);
        });
        rows.sort(Comparator.comparing(row -> row.get("name").toString(), String.CASE_INSENSITIVE_ORDER));
        return rows;
    }

    private record Player(String name, String textures) {}

    private Map<UUID, Player> snapshot() {
        if (!server.isRunning() || server.getPlayerList() == null) return Map.of();
        try {
            return server.submit(() -> {
                var result = new LinkedHashMap<UUID, Player>();
                for (var player : server.getPlayerList().getPlayers()) {
                    var profile = player.getGameProfile();
                    var properties = profile.getProperties().get("textures");
                    String textures = properties.size() == 1 ? properties.iterator().next().getValue() : null;
                    result.put(profile.getId(), new Player(profile.getName(), textures));
                }
                return result;
            }).get(2, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ex) {
            // World shutdown or a stalled tick. The snapshot will be retried after the cache expires.
        }
        return Map.of();
    }

    @Override
    public Map<UUID, String> players() {
        var names = new LinkedHashMap<UUID, String>();
        snapshot().forEach((id, player) -> names.put(id, player.name));
        return names;
    }

    @Override
    public byte[] skin(UUID id) {
        var player = snapshot().get(id);
        var directory = ServerRuntime.directory();
        if (player == null || directory == null) return null;
        String issuer = directory.issuer(id);
        return "local".equals(issuer) ? service.localSkin(id) : ProfileSkins.fallback(providers, issuer, player.textures);
    }
}
