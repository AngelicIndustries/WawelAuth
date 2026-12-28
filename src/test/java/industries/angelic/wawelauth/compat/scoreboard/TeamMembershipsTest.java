package industries.angelic.wawelauth.compat.scoreboard;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardSaveData;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

public class TeamMembershipsTest {

    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);
    private TeamMemberships owners;
    private Scoreboard board;

    @Before
    public void setup() {
        owners = new TeamMemberships();
        board = new Scoreboard() {

            @Override
            public void removePlayerFromTeam(String name, ScorePlayerTeam team) {
                super.removePlayerFromTeam(name, team);
                owners.removed(name);
            }

            @Override
            public void func_96513_c(ScorePlayerTeam team) {
                owners.deleted(team);
            }
        };
    }

    private void assign(UUID id, String name, String team) {
        if (board.getTeam(team) == null) board.createTeam(team);
        Assert.assertTrue(board.func_151392_a(name, team));
        owners.assigned(name, id);
    }

    private void expect(String name, String team) {
        Assert.assertSame(team == null ? null : board.getTeam(team), board.getPlayersTeam(name));
        if (team != null) Assert.assertTrue(
            board.getTeam(team)
                .getMembershipCollection()
                .contains(name));
    }

    private NBTTagCompound save() {
        ScoreboardSaveData data = new ScoreboardSaveData();
        data.func_96499_a(board);
        NBTTagCompound root = new NBTTagCompound();
        data.writeToNBT(root);
        owners.write(board, root);
        return root;
    }

    private void reload(NBTTagCompound root) {
        setup();
        ScoreboardSaveData data = new ScoreboardSaveData();
        data.readFromNBT(root);
        data.func_96499_a(board);
        owners.read(board, root);
    }

    @Test
    public void twoOwnersCanKeepDifferentTeamsAcrossRestartsAndRenames() {
        assign(A, "Twin", "Red");
        owners.join(board, B, "Twin");
        expect("Twin", null);
        assign(B, "Twin", "Blue");
        reload(save());
        owners.join(board, A, "Twin");
        expect("Twin", "Red");
        reload(save());
        owners.join(board, B, "Other");
        expect("Twin", "Red");
        expect("Other", "Blue");
        owners.join(board, A, "Renamed");
        expect("Twin", null);
        expect("Renamed", "Red");
    }

    @Test
    public void removingOneOfTwoMembersOfTheSameTeamKeepsTheOther() {
        assign(A, "Twin", "Red");
        owners.join(board, B, "Twin");
        assign(B, "Twin", "Red");
        reload(save());
        owners.join(board, A, "Twin");
        expect("Twin", "Red");
        board.removePlayerFromTeams("Twin");
        reload(save());
        owners.join(board, B, "Twin");
        expect("Twin", "Red");
        owners.join(board, A, "Twin");
        expect("Twin", null);
    }

    @Test
    public void metadataKeepsHiddenMembersButDeletingAndRecreatingClearsThem() {
        assign(A, "Twin", "Red");
        owners.join(board, B, "Twin");
        board.getTeam("Red")
            .setNamePrefix("R");
        owners.join(board, A, "Twin");
        expect("Twin", "Red");
        owners.join(board, B, "Twin");
        assign(B, "Twin", "Red");
        board.removeTeam(board.getTeam("Red"));
        board.createTeam("Red");
        owners.join(board, A, "Twin");
        expect("Twin", null);
        owners.join(board, B, "Twin");
        expect("Twin", null);
        Assert.assertFalse(save().hasKey("WawelAuthTeamsV1"));
    }

    @Test
    public void unownedOfflineOrLegacyEntriesAreHeldOnlyWhenAPlayerUsesTheName() {
        board.createTeam("Red");
        board.func_151392_a("#counter", "Red");
        board.func_151392_a("Twin", "Red");
        NBTTagCompound vanilla = save();
        Assert.assertFalse(vanilla.hasKey("WawelAuthTeamsV1"));
        reload(vanilla);
        Assert.assertEquals("Red", owners.join(board, A, "Twin"));
        expect("Twin", null);
        reload(save());
        Assert.assertEquals(
            1,
            save().getTagList("WawelAuthTeamsV1", 10)
                .tagCount());
        owners.join(board, B, "Twin");
        expect("Twin", null);
        expect("#counter", "Red");
        assign(B, "Twin", "Blue");
        Assert.assertEquals(
            1,
            save().getTagList("WawelAuthTeamsV1", 10)
                .tagCount());
    }

    @Test
    public void changedVanillaEntryDoesNotGetAnOldOwner() {
        assign(A, "Twin", "Red");
        board.createTeam("Blue");
        NBTTagCompound root = save();
        root.getTagList("WawelAuthTeamsV1", 10)
            .getCompoundTagAt(0)
            .setString("Team", "Blue");
        reload(root);
        Assert.assertEquals("Red", owners.join(board, A, "Twin"));
        expect("Twin", null);
    }

    @Test
    public void seededSwitchesMatchAnIndependentUuidRoster() {
        Random random = new Random(67);
        Map<UUID, String> roster = new HashMap<>();
        for (int step = 0; step < 5000; step++) {
            UUID id = new UUID(0, random.nextInt(8));
            String name = "Player" + random.nextInt(3);
            String team = "Team" + random.nextInt(4);
            String context = "step " + step + ", profile " + id.getLeastSignificantBits() + " as " + name;
            Assert.assertNull(context, owners.join(board, id, name));
            ScorePlayerTeam actual = board.getPlayersTeam(name);
            Assert.assertEquals(context, roster.get(id), actual == null ? null : actual.getRegisteredName());
            switch (random.nextInt(6)) {
                case 0:
                case 1:
                    assign(id, name, team);
                    roster.put(id, team);
                    break;
                case 2:
                    board.removePlayerFromTeams(name);
                    roster.remove(id);
                    break;
                case 3:
                    if (board.getTeam(team) != null) board.removeTeam(board.getTeam(team));
                    board.createTeam(team);
                    roster.values()
                        .removeIf(team::equals);
                    break;
                case 4:
                    reload(save());
                    break;
                default:
                    // Reconnect without changing the roster.
                    break;
            }
            expect(name, roster.get(id));
        }
    }
}
