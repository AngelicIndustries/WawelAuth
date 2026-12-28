package industries.angelic.wawelauth.compat.scoreboard;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.Scoreboard;

import com.google.common.collect.BiMap;
import com.google.common.collect.HashBiMap;

/**
 * Vanilla can show one team per name. Leave the last owner's entry visible for offline lookups
 * until another profile needs that name. Only displaced memberships need a separate team value.
 */
public final class TeamMemberships {

    private static final String KEY = "WawelAuthTeamsV1";
    private final BiMap<String, UUID> visible = HashBiMap.create();
    private final Map<UUID, String> displaced = new HashMap<>();
    private final Map<String, String> unclaimed = new HashMap<>();

    public void assigned(String name, UUID owner) {
        visible.forcePut(name, owner);
        displaced.remove(owner);
        unclaimed.remove(name);
    }

    public void removed(String name) {
        visible.remove(name);
    }

    public void deleted(ScorePlayerTeam team) {
        for (Object member : team.getMembershipCollection()) visible.remove(member);
        String id = team.getRegisteredName();
        displaced.values()
            .removeIf(id::equals);
        unclaimed.values()
            .removeIf(id::equals);
    }

    /** Before the initial team packets. Returns the name-only team needing operator review, if any. */
    public String join(Scoreboard board, UUID id, String name) {
        String previous = visible.inverse()
            .get(id);
        if (name.equals(previous)) return null;

        String restore = displaced.remove(id);
        if (previous != null) {
            restore = teamOf(board, previous);
            visible.remove(previous);
            board.removePlayerFromTeams(previous);
        }

        String current = teamOf(board, name);
        String legacy = null;
        if (current != null) {
            UUID owner = visible.remove(name);
            if (owner != null) {
                displaced.put(owner, current);
            } else {
                unclaimed.put(name, current);
                legacy = current;
            }
            board.removePlayerFromTeams(name);
        }
        // Use vanilla mutations even if both owners belong to the same team. They mark the
        // save data dirty and send the correct deltas to players already watching the board.
        if (restore != null && board.func_151392_a(name, restore)) visible.put(name, id);
        return legacy;
    }

    private static String teamOf(Scoreboard board, String name) {
        ScorePlayerTeam team = board.getPlayersTeam(name);
        return team == null ? null : team.getRegisteredName();
    }

    /** Keep ownership in the same scoreboard.dat write as the vanilla Players lists. */
    public void write(Scoreboard board, NBTTagCompound root) {
        NBTTagList rows = new NBTTagList();
        visible.forEach((name, id) -> append(rows, id, name, teamOf(board, name)));
        displaced.forEach((id, team) -> append(rows, id, null, team));
        unclaimed.forEach((name, team) -> append(rows, null, name, team));
        if (rows.tagCount() > 0) root.setTag(KEY, rows);
        else root.removeTag(KEY);
    }

    private static void append(NBTTagList rows, UUID id, String name, String team) {
        if (team == null) return;
        NBTTagCompound row = new NBTTagCompound();
        if (id != null) row.setString("Owner", id.toString());
        if (name != null) row.setString("Name", name);
        row.setString("Team", team);
        rows.appendTag(row);
    }

    public void read(Scoreboard board, NBTTagCompound root) {
        visible.clear();
        displaced.clear();
        unclaimed.clear();
        NBTTagList rows = root.getTagList(KEY, 10);
        for (int i = 0; i < rows.tagCount(); i++) {
            NBTTagCompound row = rows.getCompoundTagAt(i);
            String team = row.getString("Team");
            if (board.getTeam(team) == null) continue;
            String name = row.getString("Name");
            if (!row.hasKey("Owner")) {
                if (!name.isEmpty()) unclaimed.put(name, team);
                continue;
            }
            UUID id;
            try {
                id = UUID.fromString(row.getString("Owner"));
            } catch (IllegalArgumentException malformed) {
                continue;
            }
            if (visible.containsValue(id) || displaced.containsKey(id)) continue;
            if (name.isEmpty()) displaced.put(id, team);
            else if (team.equals(teamOf(board, name))) visible.putIfAbsent(name, id);
        }
    }
}
