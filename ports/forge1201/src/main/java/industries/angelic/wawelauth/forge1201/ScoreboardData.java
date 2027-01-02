package industries.angelic.wawelauth.forge1201;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import industries.angelic.wawelauth.wawelcore.identity.ScoreboardOwners;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/** Keep ownership inside the same scoreboard.dat write as the rows it describes. */
final class ScoreboardData {
    static final String OWNERS = "WawelAuthOwnersV1";

    // Validate before committing a world review. Vanilla treats an exception inside its loader as an empty board.
    static ScoreboardOwners read(Path world) throws IOException {
        Path path = world.resolve("data/scoreboard.dat");
        if (Files.notExists(path)) return new ScoreboardOwners(Set.of());
        try (var input = new BufferedInputStream(Files.newInputStream(path))) {
            input.mark(2);
            boolean compressed = input.read() == 0x1f && input.read() == 0x8b;
            input.reset();
            CompoundTag root = compressed ? NbtIo.readCompressed(input) : NbtIo.read(new DataInputStream(input));
            if (root == null || !root.contains("data", Tag.TAG_COMPOUND)) throw new IOException("Invalid " + path);
            return owners(root.getCompound("data"));
        } catch (RuntimeException invalid) {
            throw new IOException("Invalid scoreboard ownership in " + path, invalid);
        }
    }

    static ScoreboardOwners owners(CompoundTag data) {
        // Pre-upgrade boards have no distinction between a player's existing name and an unowned row.
        // Preserve the board in place and let the reviewed directory establish ownership on the next save.
        if (!data.contains(OWNERS)) return new ScoreboardOwners(Set.of());
        var owners = new ScoreboardOwners(holders(data));
        if (!(data.get(OWNERS) instanceof ListTag rows)) throw new IllegalArgumentException("Invalid " + OWNERS);
        for (var tag : rows) {
            if (!(tag instanceof CompoundTag row) || !row.hasUUID("UUID") || !LoginDirectory.validName(row.getString("Name")))
                throw new IllegalArgumentException("Invalid scoreboard owner");
            owners.record(row.getString("Name"), row.getUUID("UUID"), row.getString("Issuer"));
        }
        return owners;
    }

    static void save(CompoundTag data, ServerNames names) {
        var rows = new ListTag();
        for (var name : holders(data)) {
            var owner = names.find(name);
            if (owner == null || !name.equals(owner.name)) continue;
            var row = new CompoundTag();
            row.putString("Name", name);
            row.putUUID("UUID", owner.id);
            row.putString("Issuer", owner.issuer);
            rows.add(row);
        }
        data.put(OWNERS, rows);
    }

    private static Set<String> holders(CompoundTag data) {
        var names = new HashSet<String>();
        for (var tag : data.getList("PlayerScores", Tag.TAG_COMPOUND)) names.add(((CompoundTag) tag).getString("Name"));
        for (var tag : data.getList("Teams", Tag.TAG_COMPOUND)) {
            for (var member : ((CompoundTag) tag).getList("Players", Tag.TAG_STRING)) names.add(member.getAsString());
        }
        return names;
    }

    // Change only the holder fields before vanilla builds its indexes. This preserves Locked, zeroes and mod tags.
    static void rename(CompoundTag data, Map<String, String> moves) {
        if (moves.isEmpty()) return;
        for (var tag : data.getList("PlayerScores", Tag.TAG_COMPOUND)) {
            var score = (CompoundTag) tag;
            var to = moves.get(score.getString("Name"));
            if (to != null) score.putString("Name", to);
        }
        for (var tag : data.getList("Teams", Tag.TAG_COMPOUND)) {
            var members = ((CompoundTag) tag).getList("Players", Tag.TAG_STRING);
            for (int i = 0; i < members.size(); i++) {
                var to = moves.get(members.getString(i));
                if (to != null) members.set(i, StringTag.valueOf(to));
            }
        }
    }
}
