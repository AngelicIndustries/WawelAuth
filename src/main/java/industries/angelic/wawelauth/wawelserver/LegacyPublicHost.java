package industries.angelic.wawelauth.wawelserver;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.management.ServerConfigurationManager;

import com.mojang.authlib.GameProfile;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;
import industries.angelic.wawelauth.Config;
import industries.angelic.wawelauth.Tags;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.compat.dynmap.DynmapSkinUrlResolver;
import industries.angelic.wawelauth.wawelcore.data.WawelProfile;
import industries.angelic.wawelauth.wawelcore.util.StringUtil;

/** 1.7.10 player, mod and server access for the shared public page. */
final class LegacyPublicHost implements PublicPageService.Host {

    private static final int MAX_HTTP_BYTES = 4_194_304;

    @Override
    public String minecraftVersion() {
        return "1.7.10";
    }

    @Override
    public String version() {
        return Tags.VERSION;
    }

    @Override
    public File configDir() {
        return Config.getConfigDir();
    }

    @Override
    public Map<UUID, String> players() {
        Map<UUID, String> rows = new LinkedHashMap<>();
        MinecraftServer server = MinecraftServer.getServer();
        ServerConfigurationManager configManager = server == null ? null : server.getConfigurationManager();
        if (configManager == null) {
            return rows;
        }

        for (Object rawPlayer : configManager.playerEntityList) {
            if (!(rawPlayer instanceof EntityPlayerMP)) {
                continue;
            }
            EntityPlayerMP player = (EntityPlayerMP) rawPlayer;
            GameProfile profile = player.getGameProfile();
            if (profile == null || profile.getId() == null) {
                continue;
            }

            rows.put(profile.getId(), profile.getName());
        }
        return rows;
    }

    @Override
    public boolean isDynmapInstalled() {
        return Loader.isModLoaded("dynmap") || Loader.isModLoaded("Dynmap") || Loader.isModLoaded("gtnh-web-map");
    }

    @Override
    public String resolveMotd() {
        String live = StringUtil.trimToNull(invokeString(MinecraftServer.getServer(), "getMOTD", "getServerMOTD"));
        if (live != null) {
            return live;
        }
        return readServerProperty("motd", "Minecraft Server");
    }

    @Override
    public Integer resolveMaxPlayers() {
        Object configManager = null;
        MinecraftServer server = MinecraftServer.getServer();
        if (server != null) {
            configManager = server.getConfigurationManager();
        }
        Integer live = invokeInteger(configManager, "getMaxPlayers", "func_72352_l");
        if (live != null && live.intValue() > 0) {
            return live;
        }
        String property = StringUtil.trimToNull(readServerProperty("max-players", null));
        if (property == null) {
            return null;
        }
        try {
            int parsed = Integer.parseInt(property);
            return parsed > 0 ? Integer.valueOf(parsed) : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    @Override
    public byte[] skin(UUID uuid) {
        GameProfile profile = findConnectedPlayerProfile(uuid);
        if (profile == null) {
            return null;
        }

        String skinUrl = DynmapSkinUrlResolver.resolveFromProfile(profile);
        if (skinUrl == null) {
            skinUrl = resolveLocalSkinUrl(uuid);
        }
        if (skinUrl == null) {
            return null;
        }

        return fetchBinary(skinUrl, MAX_HTTP_BYTES);
    }

    private static GameProfile findConnectedPlayerProfile(UUID uuid) {
        MinecraftServer server = MinecraftServer.getServer();
        ServerConfigurationManager configManager = server == null ? null : server.getConfigurationManager();
        if (configManager == null) {
            return null;
        }

        for (Object rawPlayer : configManager.playerEntityList) {
            if (!(rawPlayer instanceof EntityPlayerMP)) {
                continue;
            }
            GameProfile profile = ((EntityPlayerMP) rawPlayer).getGameProfile();
            if (profile != null && uuid.equals(profile.getId())) {
                return profile;
            }
        }
        return null;
    }

    private static String resolveLocalSkinUrl(UUID uuid) {
        WawelServer server = WawelServer.instance();
        if (server == null || server.getProfileDAO() == null) {
            return null;
        }
        WawelProfile profile = server.getProfileDAO()
            .findByUuid(uuid);
        if (profile == null || StringUtil.trimToNull(profile.getSkinHash()) == null) {
            return null;
        }
        String apiRoot = StringUtil.trimToNull(
            server.getServerConfig()
                .getEffectiveApiRoot());
        return apiRoot == null ? null : apiRoot + "/textures/" + profile.getSkinHash();
    }

    private static String readServerProperty(String key, String fallback) {
        File file = resolveServerPropertiesFile();
        if (file == null || !file.isFile()) {
            return fallback;
        }
        Properties properties = new Properties();
        try (FileInputStream in = new FileInputStream(file)) {
            properties.load(in);
        } catch (IOException e) {
            WawelAuth.LOG.warn("Failed to read server.properties for public page: {}", e.getMessage());
            return fallback;
        }
        String value = StringUtil.trimToNull(properties.getProperty(key));
        return value != null ? value : fallback;
    }

    @Override
    public List<Map<String, Object>> resolveInstalledMods() {
        List<Map<String, Object>> rows = new ArrayList<>();
        List<ModContainer> mods = Loader.instance()
            .getActiveModList();
        if (mods == null) {
            return rows;
        }

        for (ModContainer mod : mods) {
            if (mod == null) {
                continue;
            }

            String name = StringUtil.trimToNull(mod.getName());
            String version = StringUtil.trimToNull(mod.getVersion());
            File source = mod.getSource();
            String filename = source == null ? null : StringUtil.trimToNull(source.getName());

            if (name == null) {
                name = StringUtil.trimToNull(mod.getModId());
            }
            if (name == null) {
                continue;
            }

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", name);
            row.put("version", version);
            row.put("filename", filename);
            rows.add(row);
        }

        rows.sort(
            (a, b) -> String.valueOf(a.get("name"))
                .compareToIgnoreCase(String.valueOf(b.get("name"))));
        return rows;
    }

    private static File resolveServerPropertiesFile() {
        MinecraftServer server = MinecraftServer.getServer();
        return server != null ? server.getFile("server.properties") : null;
    }

    @Override
    public File resolveServerDirectoryFile(String name) {
        MinecraftServer server = MinecraftServer.getServer();
        return server != null ? server.getFile(name) : null;
    }

    private static String invokeString(Object target, String... methodNames) {
        if (target == null) {
            return null;
        }
        for (String methodName : methodNames) {
            try {
                Object value = target.getClass()
                    .getMethod(methodName)
                    .invoke(target);
                if (value instanceof String) {
                    return (String) value;
                }
            } catch (Exception ignored) {}
        }
        return null;
    }

    private static byte[] fetchBinary(String url, int maxBytes) {
        java.net.HttpURLConnection conn = null;
        try {
            conn = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            conn.setConnectTimeout(10_000);
            conn.setReadTimeout(15_000);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Accept", "*/*");
            int status = conn.getResponseCode();
            if (status != 200) {
                return null;
            }
            InputStream stream = conn.getInputStream();
            return readAll(stream, maxBytes);
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static byte[] readAll(InputStream in, int maxBytes) throws IOException {
        try (InputStream input = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int total = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new IOException("Response too large");
                }
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }

    private static Integer invokeInteger(Object target, String... methodNames) {
        if (target == null) {
            return null;
        }
        for (String methodName : methodNames) {
            try {
                Object value = target.getClass()
                    .getMethod(methodName)
                    .invoke(target);
                if (value instanceof Number) {
                    return Integer.valueOf(((Number) value).intValue());
                }
            } catch (Exception ignored) {}
        }
        return null;
    }

}
