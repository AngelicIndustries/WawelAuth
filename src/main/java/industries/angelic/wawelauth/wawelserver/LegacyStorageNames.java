package industries.angelic.wawelauth.wawelserver;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.function.BiConsumer;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants;

import cpw.mods.fml.common.Loader;

/** Read-only inventory of private channels and rooms, including owners absent from playerdata. */
final class LegacyStorageNames {

    private static final Pattern CHANNEL = Pattern.compile("[0-9]+\\|(.+)\\|(?:item|liquid)", Pattern.DOTALL);
    private static final String PUBLIC = "global";

    private LegacyStorageNames() {}

    static UnaryOperator<String> rules() {
        return rules(Loader.isModLoaded("EnderStorage"), Loader.isModLoaded("GalacticraftCore"));
    }

    static UnaryOperator<String> rules(boolean ender, boolean galacticraft) {
        return name -> {
            // Station ownership strips dots. EnderStorage uses a literal owner for public channels.
            String key = galacticraft ? name.replace(".", "") : name;
            return ender && PUBLIC.equalsIgnoreCase(key) ? "" : key;
        };
    }

    static void collect(File world, BiConsumer<String, String> found) throws IOException {
        enderStorage(new File(world, "EnderStorage"), found);
        File rooms = new File(world, "data/SpectreHandler.dat");
        if (rooms.isFile()) {
            NBTTagCompound data = LegacyPlayerFiles.read(rooms)
                .getCompoundTag("data");
            NBTTagList players = data.getTagList("playerList", Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < players.tagCount(); i++) {
                String name = players.getCompoundTagAt(i)
                    .getString("playerName");
                if (!name.isEmpty()) found.accept("RandomThings", name);
            }
        }
    }

    private static void enderStorage(File folder, BiConsumer<String, String> found) throws IOException {
        File first = new File(folder, "data1.dat");
        File second = new File(folder, "data2.dat");
        if (!first.exists() && !second.exists()) return;
        // Only the bank selected by lock.dat is current. The other may contain deleted channels.
        int bank;
        try (InputStream in = Files.newInputStream(new File(folder, "lock.dat").toPath())) {
            bank = in.read();
        }
        if (bank != 0 && bank != 1) throw new IOException("Invalid EnderStorage lock in " + folder);
        File active = bank == 0 ? first : second;
        for (Object raw : LegacyPlayerFiles.read(active)
            .func_150296_c()) {
            Matcher channel = CHANNEL.matcher((String) raw);
            if (channel.matches() && !PUBLIC.equals(channel.group(1))) found.accept("EnderStorage", channel.group(1));
        }
    }
}
