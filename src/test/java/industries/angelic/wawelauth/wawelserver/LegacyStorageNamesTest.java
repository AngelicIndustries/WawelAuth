package industries.angelic.wawelauth.wawelserver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import industries.angelic.wawelauth.wawelcore.identity.ServerNames;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteServerNames;

public class LegacyStorageNamesTest {

    @Rule
    public final TemporaryFolder world = new TemporaryFolder();

    @Test
    public void usesOnlyPrivateChannelsInTheActiveBank() throws Exception {
        File folder = world.newFolder("EnderStorage");
        Files.write(new File(folder, "lock.dat").toPath(), new byte[] { 1 });
        Files.write(new File(folder, "data1.dat").toPath(), new byte[] { 0 });
        NBTTagCompound channels = new NBTTagCompound();
        for (String key : new String[] { "20|Jack|liquid", "201|global|item", "13|A|B|item", "4|Bob|unknown",
            "bogus" }) {
            channels.setTag(key, new NBTTagCompound());
        }
        CompressedStreamTools.writeCompressed(channels, new FileOutputStream(new File(folder, "data2.dat")));
        List<String> found = new ArrayList<>();
        LegacyStorageNames.collect(world.getRoot(), (source, name) -> found.add(source + "/" + name));
        assertEquals(2, found.size());
        assertTrue(found.containsAll(Arrays.asList("EnderStorage/Jack", "EnderStorage/A|B")));
        Files.write(new File(folder, "lock.dat").toPath(), new byte[] { 2 });
        assertThrows(IOException.class, () -> LegacyStorageNames.collect(world.getRoot(), (s, n) -> fail()));
    }

    @Test
    public void modKeysApplyOnlyToAllocationAndSurviveReopen() throws Exception {
        SqliteDatabase db = new SqliteDatabase(world.newFile("names.db"));
        db.initialize();
        try {
            SqliteServerNames store = new SqliteServerNames(db);
            ServerNames plain = new ServerNames(store);
            assertEquals("global", plain.reserve(UUID.randomUUID(), "local", "global").entry.name);
            ServerNames names = new ServerNames(store, false, LegacyStorageNames.rules(true, true));
            assertEquals("global_2", names.reserve(UUID.randomUUID(), "local", "global").entry.name);
            ServerNames.Reservation dotted = names.reserve(UUID.randomUUID(), "local", "A.B");
            assertEquals("ab_2", names.reserve(UUID.randomUUID(), "local", "ab").entry.name);
            dotted.cancel();
            ServerNames.Reservation original = names.reserve(UUID.randomUUID(), "local", "AB");
            assertEquals("AB", original.entry.name);
            original.admit();
            ServerNames reloaded = new ServerNames(store, false, LegacyStorageNames.rules(true, true));
            assertNull(reloaded.find("A.B"));
            assertEquals("A.B_2", reloaded.reserve(UUID.randomUUID(), "local", "A.B").entry.name);
        } finally {
            db.close();
        }
    }

    @Test
    public void roomRosterUsesExactNamesAndSkipsEmptyRows() throws Exception {
        NBTTagList players = new NBTTagList();
        for (String name : new String[] { "Owner", "", "owner" }) {
            NBTTagCompound row = new NBTTagCompound();
            row.setString("playerName", name);
            players.appendTag(row);
        }
        NBTTagCompound root = new NBTTagCompound();
        NBTTagCompound data = new NBTTagCompound();
        data.setTag("playerList", players);
        root.setTag("data", data);
        File rooms = new File(world.newFolder("data"), "SpectreHandler.dat");
        CompressedStreamTools.writeCompressed(root, new FileOutputStream(rooms));
        List<String> found = new ArrayList<>();
        LegacyStorageNames.collect(world.getRoot(), (source, name) -> found.add(name));
        assertEquals(Arrays.asList("Owner", "owner"), found);
    }
}
