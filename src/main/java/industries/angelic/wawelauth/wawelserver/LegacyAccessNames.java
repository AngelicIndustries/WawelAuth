package industries.angelic.wawelauth.wawelserver;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants;

/** Names used for access checks. Neither a frequency owner nor a station invite proves a player's identity. */
final class LegacyAccessNames {

    static final String STATION_OWNER = "Galacticraft station owner (dots removed)";
    private static final Pattern STATION = Pattern.compile("spacestation_-?[0-9]+\\.dat");

    private LegacyAccessNames() {}

    static void collect(File world, BiConsumer<String, String> found) throws IOException {
        frequencies(new File(world, "RedstoneEther/fprop.dat"), found);
        File data = new File(world, "data");
        if (!data.exists()) return;
        File[] stations = data.listFiles(
            file -> file.isFile() && STATION.matcher(file.getName())
                .matches());
        if (stations == null) throw new IOException("Cannot list Galacticraft stations in " + data);
        Arrays.sort(stations);
        for (File station : stations) stationAccess(station, found);
    }

    private static void frequencies(File file, BiConsumer<String, String> found) throws IOException {
        if (!file.exists()) return;
        // CodeChicken SimpleProperties reads literal lines in the JVM charset. The last value for each key wins.
        Map<String, String> owners = new LinkedHashMap<>();
        try (BufferedReader input = Files.newBufferedReader(file.toPath(), Charset.defaultCharset())) {
            String line;
            while ((line = input.readLine()) != null) {
                int equals = line.indexOf('=');
                if (equals < 0) continue;
                String key = line.substring(0, equals);
                if (!key.endsWith(".owner")) continue;
                try {
                    int frequency = Integer.parseInt(key.substring(0, key.indexOf('.')));
                    if (frequency > 0 && frequency <= 5000) owners.put(key, line.substring(equals + 1));
                } catch (NumberFormatException ignored) {
                    // WR-CBE's SaveManager discards keys without a numeric frequency.
                }
            }
        }
        for (String owner : owners.values()) if (!owner.isEmpty()) found.accept("WR-CBE", owner);
    }

    private static void stationAccess(File file, BiConsumer<String, String> found) throws IOException {
        NBTTagCompound data = LegacyPlayerFiles.read(file)
            .getCompoundTag("data");
        // checkAllStations also strips dots from the joining name. ServerNames applies this rule when allocating names.
        String owner = data.getString("owner")
            .replace(".", "");
        if (!owner.isEmpty()) found.accept(STATION_OWNER, owner);
        // Invites use raw profile names and survive a temporary change to public access.
        NBTTagList players = data.getTagList("allowedPlayers", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < players.tagCount(); i++) {
            String name = players.getCompoundTagAt(i)
                .getString("allowedPlayer");
            if (!name.isEmpty()) found.accept("Galacticraft station invite", name);
        }
    }
}
