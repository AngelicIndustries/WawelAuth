package industries.angelic.wawelauth.compat.scoreboard;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.scoreboard.Score;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.Scoreboard;

import com.google.common.collect.BiMap;
import com.google.common.collect.HashBiMap;

/**
 * A vanilla score reset removes every objective for one name. Move that entire row together.
 * The visible row stays live in vanilla so commands, criteria and selectors see the same values.
 */
public final class ObjectiveScores {

    private static final String KEY = "WawelAuthScoresV1";
    private final BiMap<String, UUID> visible = HashBiMap.create();
    private final Map<UUID, Map<String, Integer>> displaced = new HashMap<>();
    private final Map<String, Map<String, Integer>> unclaimed = new HashMap<>();

    public void assigned(String name, UUID id) {
        visible.put(name, id);
    }

    public void reset(String name) {
        visible.remove(name);
    }

    public void deleted(Scoreboard board, ScoreObjective objective) {
        visible.keySet()
            .removeIf(
                name -> board.func_96510_d(name)
                    .isEmpty());
        removeObjective(displaced, objective.getName());
        removeObjective(unclaimed, objective.getName());
    }

    private static void removeObjective(Map<?, Map<String, Integer>> rows, String objective) {
        rows.values()
            .removeIf(values -> {
                values.remove(objective);
                return values.isEmpty();
            });
    }

    /** Run before sending the join snapshot. Return true if an unowned row was held for review. */
    public boolean join(Scoreboard board, UUID id, String name) {
        String previous = visible.inverse()
            .get(id);
        if (name.equals(previous)) return false;

        Map<String, Integer> restore = displaced.remove(id);
        if (previous != null) restore = take(board, previous);

        UUID owner = visible.get(name);
        Map<String, Integer> current = take(board, name);
        if (!current.isEmpty()) {
            if (owner != null) displaced.put(owner, current);
            else unclaimed.computeIfAbsent(name, key -> new HashMap<>())
                .putAll(current);
        }

        if (restore != null) {
            restore.forEach((objective, points) -> {
                ScoreObjective target = board.getObjective(objective);
                if (target == null) return;
                Score score = board.func_96529_a(name, target);
                // A newly created score starts at zero. Vanilla only sends changed values.
                if (points == 0) board.func_96536_a(score);
                else score.setScorePoints(points);
            });
            if (!board.func_96510_d(name)
                .isEmpty()) assigned(name, id);
        }
        return owner == null && !current.isEmpty();
    }

    private Map<String, Integer> take(Scoreboard board, String name) {
        Map<String, Integer> values = new HashMap<>();
        for (Score score : board.func_96510_d(name)
            .values()) {
            values.put(
                score.func_96645_d()
                    .getName(),
                score.getScorePoints());
        }
        reset(name);
        // This sends a single remove packet to existing observers, before any replacement scores.
        if (!values.isEmpty()) board.func_96515_c(name);
        return values;
    }

    /** Vanilla already serializes visible values in PlayerScores. Only hidden rows need a second copy. */
    public void write(Scoreboard board, NBTTagCompound root) {
        NBTTagList rows = new NBTTagList();
        visible.forEach(
            (name, id) -> {
                if (!board.func_96510_d(name)
                    .isEmpty()) append(rows, id, name, null);
            });
        displaced.forEach((id, values) -> append(rows, id, null, values));
        unclaimed.forEach((name, values) -> append(rows, null, name, values));
        if (rows.tagCount() == 0) root.removeTag(KEY);
        else root.setTag(KEY, rows);
    }

    private static void append(NBTTagList rows, UUID id, String name, Map<String, Integer> values) {
        NBTTagCompound row = new NBTTagCompound();
        if (id != null) row.setString("Owner", id.toString());
        if (name != null) row.setString("Name", name);
        if (values != null) {
            NBTTagCompound scores = new NBTTagCompound();
            values.forEach(scores::setInteger);
            row.setTag("Scores", scores);
        }
        rows.appendTag(row);
    }

    public void read(Scoreboard board, NBTTagCompound root) {
        visible.clear();
        displaced.clear();
        unclaimed.clear();
        NBTTagList rows = root.getTagList(KEY, 10);
        for (int i = 0; i < rows.tagCount(); i++) {
            NBTTagCompound row = rows.getCompoundTagAt(i);
            String name = row.getString("Name");
            UUID id = null;
            if (row.hasKey("Owner")) {
                try {
                    id = UUID.fromString(row.getString("Owner"));
                } catch (IllegalArgumentException malformed) {
                    continue;
                }
                if (visible.containsValue(id) || displaced.containsKey(id)) continue;
            }
            if (id != null && !name.isEmpty()) {
                if (!row.hasKey("Scores") && !board.func_96510_d(name)
                    .isEmpty()) visible.putIfAbsent(name, id);
                continue;
            }
            NBTTagCompound scores = row.getCompoundTag("Scores");
            Map<String, Integer> values = new HashMap<>();
            for (Object key : scores.func_150296_c()) {
                String objective = (String) key;
                if (scores.hasKey(objective, 3) && board.getObjective(objective) != null) {
                    values.put(objective, scores.getInteger(objective));
                }
            }
            if (values.isEmpty()) continue;
            if (id != null) displaced.put(id, values);
            else if (!name.isEmpty()) unclaimed.put(name, values);
        }
    }
}
