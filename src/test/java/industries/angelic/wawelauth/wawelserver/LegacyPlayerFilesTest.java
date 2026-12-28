package industries.angelic.wawelauth.wawelserver;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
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

public class LegacyPlayerFilesTest {

    @Rule
    public final TemporaryFolder server = new TemporaryFolder();
    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();

    private List<String> collect(File world) throws IOException {
        List<String> result = new ArrayList<>();
        LegacyPlayerFiles.collect(world, server.getRoot(), id -> true, (id, name) -> result.add(id + "/" + name));
        return result;
    }

    @Test
    public void cacheOnlyNamesDoNotEstablishPlayerRecords() throws IOException {
        File world = server.newFolder("custom-world");
        File players = server.newFolder("custom-world", "playerdata");
        write(new File(players, first + ".dat"), new NBTTagCompound());
        Files.createFile(new File(players, second + ".dat.tmp").toPath());
        Files.createFile(new File(players, "1-2-3-4-5.dat").toPath());
        File cache = server.newFile("usercache.json");
        String entries = "[null,{\"uuid\":\"invalid\"},{\"uuid\":\"" + first
            + "\",\"name\":\"Jack\"},"
            + "{\"uuid\":\""
            + second
            + "\",\"name\":\"jack\"}]";
        byte[] original = entries.getBytes(StandardCharsets.UTF_8);
        Files.write(cache.toPath(), original);

        assertEquals(Arrays.asList(first + "/null", first + "/Jack", second + "/jack"), collect(world));
        assertArrayEquals(original, Files.readAllBytes(cache.toPath()));
    }

    @Test
    public void crucibleNamesSupplementOnlyMissingPlayers() throws IOException {
        File world = server.newFolder("world");
        File players = server.newFolder("world", "playerdata");
        NBTTagCompound root = new NBTTagCompound();
        NBTTagCompound bukkit = new NBTTagCompound();
        root.setTag("bukkit", bukkit);
        bukkit.setString("lastKnownName", "WaTwin");
        write(new File(players, first + ".dat"), root);
        bukkit.setString("lastKnownName", "WaTwin_2");
        write(new File(players, second + ".dat"), root);

        List<String> result = new ArrayList<>();
        LegacyPlayerFiles.collect(world, server.getRoot(), second::equals, (id, name) -> result.add(id + "/" + name));
        assertEquals(Arrays.asList(second + "/null", second + "/WaTwin_2"), result);
    }

    @Test
    public void brokenPlayerSaveStillRecordsTheUuid() throws IOException {
        File world = server.newFolder("world");
        File players = server.newFolder("world", "playerdata");
        Files.createFile(new File(players, first + ".dat").toPath());
        assertEquals(Arrays.asList(first + "/null"), collect(world));
    }

    @Test
    public void serverUtilitiesReadsTheStoredNameAndCompactUuid() throws IOException {
        File world = server.newFolder("world");
        File players = server.newFolder("world", "serverutilities", "players");
        NBTTagCompound row = new NBTTagCompound();
        row.setString(
            "UUID",
            first.toString()
                .replace("-", ""));
        row.setString("Name", "WaTwin_2");
        write(new File(players, "watwin_2.dat"), row);
        assertEquals(Arrays.asList(first + "/null", first + "/WaTwin_2"), collect(world));
    }

    @Test
    public void scoreboardSkipsUnclaimedNamesAndKeepsDisplacedOwners() throws IOException {
        File world = server.newFolder("world");
        File data = server.newFolder("world", "data");
        NBTTagCompound root = new NBTTagCompound();
        NBTTagCompound board = new NBTTagCompound();
        root.setTag("data", board);
        NBTTagList teams = new NBTTagList();
        NBTTagCompound visible = new NBTTagCompound();
        visible.setString("Owner", first.toString());
        visible.setString("Name", "WaTwin");
        teams.appendTag(visible);
        board.setTag("WawelAuthTeamsV1", teams);
        NBTTagList scores = new NBTTagList();
        NBTTagCompound displaced = new NBTTagCompound();
        displaced.setString("Owner", second.toString());
        scores.appendTag(displaced);
        NBTTagCompound unclaimed = new NBTTagCompound();
        unclaimed.setString("Name", "Points");
        scores.appendTag(unclaimed);
        board.setTag("WawelAuthScoresV1", scores);
        write(new File(data, "scoreboard.dat"), root);

        assertEquals(Arrays.asList(first + "/null", first + "/WaTwin", second + "/null"), collect(world));
    }

    @Test
    public void corruptSavedDataReportsTheFile() throws IOException {
        File world = server.newFolder("world");
        File data = server.newFolder("world", "data");
        Files.createFile(new File(data, "scoreboard.dat").toPath());
        IOException failure = assertThrows(IOException.class, () -> collect(world));
        assertTrue(
            failure.getMessage()
                .contains("scoreboard.dat"));
    }

    private static void write(File file, NBTTagCompound nbt) throws IOException {
        try (FileOutputStream output = new FileOutputStream(file)) {
            CompressedStreamTools.writeCompressed(nbt, output);
        }
    }
}
