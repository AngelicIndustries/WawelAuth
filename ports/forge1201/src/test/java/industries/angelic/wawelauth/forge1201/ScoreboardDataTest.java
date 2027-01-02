package industries.angelic.wawelauth.forge1201;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Map;
import java.util.UUID;

import industries.angelic.wawelauth.wawelcore.identity.ServerNames;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class ScoreboardDataTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    private static CompoundTag fixture() {
        var data = new CompoundTag();
        var scores = new ListTag();
        for (String name : new String[]{"A", "B", "#fixture", "a"}) {
            var score = new CompoundTag();
            score.putString("Name", name);
            score.putInt("Score", 0);
            score.putBoolean("Locked", true);
            score.putString("Extra", "keep");
            scores.add(score);
        }
        data.put("PlayerScores", scores);
        var teams = new ListTag();
        var team = new CompoundTag();
        team.putString("Name", "A");
        var players = new ListTag();
        players.add(StringTag.valueOf("A"));
        players.add(StringTag.valueOf("B"));
        team.put("Players", players);
        teams.add(team);
        data.put("Teams", teams);
        return data;
    }

    @Test
    public void renamesOnlyExactHolderFieldsEvenOnSwap() {
        var data = fixture();
        ScoreboardData.rename(data, Map.of("A", "B", "B", "A"));
        var expected = fixture();
        var scores = expected.getList("PlayerScores", Tag.TAG_COMPOUND);
        scores.getCompound(0).putString("Name", "B");
        scores.getCompound(1).putString("Name", "A");
        var members = expected.getList("Teams", Tag.TAG_COMPOUND).getCompound(0).getList("Players", Tag.TAG_STRING);
        members.set(0, StringTag.valueOf("B"));
        members.set(1, StringTag.valueOf("A"));
        assertEquals(expected, data);
    }

    @Test
    public void oldSavesKeepTheirRowsAndOnlyAssignedNamesGainOwnership() throws IOException {
        var world = temporary.newFolder().toPath();
        var file = Files.createDirectories(world.resolve("data")).resolve("scoreboard.dat").toFile();
        var directory = new ServerNames(new WorldNames(world.resolve("names.json")));
        UUID id = UUID.randomUUID();
        try (var reservation = directory.reserve(id, "local", "A")) {
            reservation.admit();
        }
        var root = new CompoundTag();
        var data = fixture();
        root.put("data", data);
        NbtIo.write(root, file);
        assertTrue(ScoreboardData.read(world).recordedNames().isEmpty());
        ScoreboardData.save(data, directory);
        NbtIo.writeCompressed(root, file);
        assertEquals(Map.of(id, "A"), ScoreboardData.read(world).recordedNames());
        data.remove(ScoreboardData.OWNERS);
        assertEquals(fixture(), data);
    }

    @Test
    public void refusesMalformedOwnershipBeforeVanillaCanOverwriteIt() {
        var data = fixture();
        data.putString(ScoreboardData.OWNERS, "invalid");
        assertThrows(IllegalArgumentException.class, () -> ScoreboardData.owners(data));
    }
}
