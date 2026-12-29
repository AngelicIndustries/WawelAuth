package industries.angelic.wawelauth.wawelserver;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class LegacyAccessNamesTest {

    @Rule
    public final TemporaryFolder world = new TemporaryFolder();

    private List<String> collect() throws IOException {
        List<String> names = new ArrayList<>();
        LegacyAccessNames.collect(world.getRoot(), (source, name) -> names.add(source + "/" + name));
        return names;
    }

    @Test
    public void missingModDataDoesNotCreateFiles() throws IOException {
        assertTrue(collect().isEmpty());
        assertArrayEquals(
            new String[0],
            world.getRoot()
                .list());
    }

    @Test
    public void onlyCurrentFrequencyOwnersCount() throws IOException {
        File dir = world.newFolder("RedstoneEther");
        File file = new File(dir, "fprop.dat");
        byte[] saved = String
            .join(
                "\n",
                "1234.owner=Previous",
                "1234.name=Label",
                "1234.owner=Jack",
                "1234.colour=9",
                "1234.n=Title",
                "5000.owner=jack",
                "5.owner=Old",
                "5.owner=",
                "6.owner=A=B",
                "0.owner=Public",
                "5001.owner=TooHigh",
                "x.owner=Invalid",
                "1234.owner",
                "7.OWNER=WrongCase")
            .getBytes(Charset.defaultCharset());
        Files.write(file.toPath(), saved);
        Files.write(new File(dir, "gprop.dat").toPath(), saved);
        assertEquals(Arrays.asList("WR-CBE/Jack", "WR-CBE/jack", "WR-CBE/A=B"), collect());
        assertArrayEquals(saved, Files.readAllBytes(file.toPath()));
    }

    @Test
    public void stationOwnersAndInvitesKeepDistinctSpellingsAndRoles() throws IOException {
        File dir = world.newFolder("data");
        File file = new File(dir, "spacestation_-12.dat");
        station(file, "Wa.Fi.rst", "Wa.First", "Guest", "");
        byte[] saved = Files.readAllBytes(file.toPath());
        station(new File(dir, "spacestation_24.dat"), "Second");
        station(new File(dir, "spacestation_24.dat.bak"), "Backup");
        station(new File(dir, "spacestation_notes.dat"), "Notes");
        station(new File(dir, "spacestation_32.dat"), "", "Other");
        assertEquals(
            Arrays.asList(
                "Galacticraft station owner (dots removed)/WaFirst",
                "Galacticraft station invite/Wa.First",
                "Galacticraft station invite/Guest",
                "Galacticraft station owner (dots removed)/Second",
                "Galacticraft station invite/Other"),
            collect());
        assertArrayEquals(saved, Files.readAllBytes(file.toPath()));
    }

    @Test
    public void unreadableStationCannotSilentlyDropOwners() throws IOException {
        world.newFolder("data");
        world.newFile("data/spacestation_7.dat");
        IOException failure = assertThrows(IOException.class, this::collect);
        assertTrue(
            failure.getMessage()
                .contains("spacestation_7.dat"));
    }

    static void station(File file, String owner, String... invites) throws IOException {
        NBTTagCompound root = new NBTTagCompound();
        NBTTagCompound data = new NBTTagCompound();
        root.setTag("data", data);
        data.setString("owner", owner);
        data.setString("spaceStationName", "Title");
        data.setBoolean("allowedAll", true);
        NBTTagList list = new NBTTagList();
        for (String invite : invites) {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setString("allowedPlayer", invite);
            list.appendTag(entry);
        }
        data.setTag("allowedPlayers", list);
        try (FileOutputStream out = new FileOutputStream(file)) {
            CompressedStreamTools.writeCompressed(root, out);
        }
    }
}
