package industries.angelic.wawelauth.wawelserver;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.util.UUIDTypeAdapter;

import industries.angelic.wawelauth.WawelAuth;

/** Read-only evidence from the overworld and server directory. None of these files establish a provider. */
final class LegacyPlayerFiles {

    private LegacyPlayerFiles() {}

    /** A null name records a saved player. Names are hints, including cache entries for players who never joined. */
    static void collect(File world, File serverRoot, Predicate<UUID> missing, BiConsumer<UUID, String> player)
        throws IOException {
        for (File file : records(new File(world, "playerdata"))) {
            UUID id = fileId(file);
            if (id != null && missing.test(id)) saved(player, id, lastKnownName(file, id));
        }

        for (File file : records(new File(world, "serverutilities/players"))) {
            NBTTagCompound row = read(file);
            // Older SU versions used UUID filenames. Current versions write lower-case names and store the ID in NBT.
            UUID id = row.hasKey("UUID") ? parseId(row.getString("UUID")) : fileId(file);
            if (id == null) throw new IOException("Invalid Server Utilities player UUID in " + file);
            if (missing.test(id)) saved(player, id, row.getString("Name"));
        }

        File scoreboard = new File(world, "data/scoreboard.dat");
        if (scoreboard.exists()) {
            NBTTagCompound data = read(scoreboard).getCompoundTag("data");
            for (String key : new String[] { "WawelAuthTeamsV1", "WawelAuthScoresV1" }) {
                NBTTagList rows = data.getTagList(key, 10);
                for (int i = 0; i < rows.tagCount(); i++) {
                    NBTTagCompound row = rows.getCompoundTagAt(i);
                    if (!row.hasKey("Owner")) continue; // Name-only scores and memberships are unclaimed.
                    UUID id = parseId(row.getString("Owner"));
                    if (id == null) throw new IOException("Invalid owner in " + scoreboard + " " + key + "[" + i + "]");
                    if (missing.test(id)) saved(player, id, row.getString("Name"));
                }
            }
        }

        // Last so callers can discard cache-only UUIDs. Vanilla caches lookups as well as admissions.
        readCache(new File(serverRoot, "usercache.json"), missing, player);
    }

    /** Crucible writes bukkit.lastKnownName. A vanilla Forge save normally has no name. */
    private static String lastKnownName(File file, UUID id) {
        try {
            NBTTagCompound row = read(file);
            if (row.hasKey("UUIDMost", 4) && row.hasKey("UUIDLeast", 4)
                && !id.equals(new UUID(row.getLong("UUIDMost"), row.getLong("UUIDLeast")))) {
                WawelAuth.LOG.warn("Ignoring the name in {} because its saved UUID differs from its filename", file);
                return "";
            }
            return row.getCompoundTag("bukkit")
                .getString("lastKnownName");
        } catch (IOException e) {
            WawelAuth.LOG.warn("Cannot read the last known name in {}. Keeping the UUID from its filename.", file);
            return "";
        }
    }

    private static void saved(BiConsumer<UUID, String> player, UUID id, String name) {
        player.accept(id, null);
        if (!name.isEmpty()) player.accept(id, name);
    }

    private static File[] records(File dir) throws IOException {
        if (!dir.exists()) return new File[0];
        File[] files = dir.listFiles(
            file -> file.isFile() && file.getName()
                .endsWith(".dat"));
        if (files == null) throw new IOException("Cannot list saved players in " + dir);
        Arrays.sort(files);
        return files;
    }

    private static NBTTagCompound read(File file) throws IOException {
        try (FileInputStream stream = new FileInputStream(file)) {
            return CompressedStreamTools.readCompressed(stream);
        } catch (IOException | RuntimeException e) {
            throw new IOException("Cannot read saved player information from " + file, e);
        }
    }

    private static UUID fileId(File file) {
        String name = file.getName();
        return parseId(name.substring(0, name.length() - 4));
    }

    private static UUID parseId(String value) {
        if (value == null || (value.length() != 36 && value.length() != 32)) return null;
        try {
            UUID id = UUIDTypeAdapter.fromString(value);
            String canonical = id.toString();
            return (value.length() == 32 ? canonical.replace("-", "") : canonical).equalsIgnoreCase(value) ? id : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static void readCache(File file, Predicate<UUID> missing, BiConsumer<UUID, String> player)
        throws IOException {
        if (!file.exists()) return;
        JsonElement cache;
        try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            cache = new JsonParser().parse(reader);
        } catch (JsonParseException e) {
            WawelAuth.LOG.warn("Skipping malformed player cache {}", file);
            return;
        }
        if (!cache.isJsonArray()) {
            WawelAuth.LOG.warn("Expected a player list in {}", file);
            return;
        }
        int invalid = 0;
        for (JsonElement element : cache.getAsJsonArray()) {
            JsonObject row = element.isJsonObject() ? element.getAsJsonObject() : null;
            UUID id = parseId(string(row, "uuid"));
            String name = string(row, "name");
            if (id == null || name == null
                || name.trim()
                    .isEmpty())
                invalid++;
            else if (missing.test(id)) player.accept(id, name);
        }
        if (invalid > 0) WawelAuth.LOG.warn("Skipped {} invalid player cache entries in {}", invalid, file);
    }

    private static String string(JsonObject row, String key) {
        JsonElement value = row == null ? null : row.get(key);
        return value != null && value.isJsonPrimitive()
            && value.getAsJsonPrimitive()
                .isString() ? value.getAsString() : null;
    }
}
