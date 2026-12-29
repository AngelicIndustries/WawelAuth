package industries.angelic.wawelauth.wawelserver;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiConsumer;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants;

/** Existing loader positions and registered pets can survive deletion of their owner's playerdata. */
final class LegacyIndexNames {

    private LegacyIndexNames() {}

    static void collect(File world, BiConsumer<String, String> found) throws IOException {
        // Validate both indexes before publishing any partial results.
        Set<String> loaders = new LinkedHashSet<>();
        Set<String> pets = new TreeSet<>();
        readLoaders(new File(world, "chickenchunks/players.dat"), loaders);
        readPets(new File(world, "data/mocreatures.dat"), pets);
        loaders.forEach(name -> found.accept("ChickenChunks", name));
        pets.forEach(name -> found.accept("MoCreatures", name));
    }

    private static void readLoaders(File file, Set<String> owners) throws IOException {
        if (!file.exists()) return;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(file)))) {
            int players = count(in, 10); // UTF length and two counts
            for (int player = 0; player < players; player++) {
                String name = in.readUTF();
                int dimensions = count(in, 8);
                boolean hasLoader = false;
                for (int d = 0; d < dimensions; d++) {
                    in.readInt(); // Dimension ID for this group of dormant loaders
                    hasLoader |= positions(in, 3);
                }
                hasLoader |= positions(in, 4); // Active loaders each include their dimension ID
                // Logging in creates an organiser even when this player has never placed a loader.
                if (hasLoader && !name.isEmpty()) owners.add(name);
            }
            if (in.read() != -1) throw new IOException("Trailing data");
        } catch (IOException e) {
            throw new IOException("Invalid ChickenChunks loader index " + file, e);
        }
    }

    private static int count(DataInputStream in, int minimumBytes) throws IOException {
        int count = in.readInt();
        // On this local file stream, available() bounds the remaining bytes without allocating from a saved count.
        if (count < 0 || count > in.available() / minimumBytes) throw new IOException("Invalid entry count " + count);
        return count;
    }

    private static boolean positions(DataInputStream in, int fields) throws IOException {
        int positions = count(in, fields * Integer.BYTES);
        for (int i = 0; i < positions; i++) {
            for (int j = 0; j < fields; j++) in.readInt();
        }
        return positions != 0;
    }

    private static void readPets(File file, Set<String> owners) throws IOException {
        if (!file.exists()) return;
        NBTTagCompound root = LegacyPlayerFiles.read(file);
        if (!root.hasKey("data", Constants.NBT.TAG_COMPOUND))
            throw new IOException("Missing pet index data in " + file);
        NBTTagCompound data = root.getCompoundTag("data");
        for (Object key : data.func_150296_c()) {
            String name = (String) key;
            if (!data.hasKey(name, Constants.NBT.TAG_COMPOUND)) throw new IOException("Invalid pet owner in " + file);
            NBTTagCompound row = data.getCompoundTag(name);
            if (!row.hasKey("TamedList", Constants.NBT.TAG_LIST)) throw new IOException("Missing TamedList in " + file);
            NBTTagList pets = (NBTTagList) row.getTag("TamedList");
            // Removing the last pet leaves an empty list. Pets in amulets remain registered.
            if (pets.tagCount() == 0) continue;
            if (pets.func_150303_d() != Constants.NBT.TAG_COMPOUND)
                throw new IOException("Invalid TamedList in " + file);
            if (!name.isEmpty() && !"NoOwner".equals(name)) owners.add(name);
        }
    }
}
