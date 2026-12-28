package industries.angelic.wawelauth.compat.scoreboard;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.scoreboard.IScoreObjectiveCriteria;
import net.minecraft.scoreboard.Score;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardSaveData;

import org.junit.Assert;
import org.junit.Test;

public class ObjectiveScoresTest {

    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);
    private static final String KEY = "WawelAuthScoresV1";

    private static class Board extends Scoreboard {

        final ObjectiveScores owners = new ObjectiveScores();
        final List<String> updates = new ArrayList<>();

        @Override
        public void func_96516_a(String name) {
            owners.reset(name);
            updates.add("clear " + name);
        }

        @Override
        public void func_96533_c(ScoreObjective objective) {
            owners.deleted(this, objective);
        }

        @Override
        public void func_96536_a(Score score) {
            updates.add(
                score.getPlayerName() + " "
                    + score.func_96645_d()
                        .getName()
                    + " "
                    + score.getScorePoints());
        }

        void set(UUID owner, String name, String objective, int value) {
            ScoreObjective target = getObjective(objective);
            if (target == null) target = addScoreObjective(objective, IScoreObjectiveCriteria.field_96641_b);
            if (owner != null) owners.assigned(name, owner);
            func_96529_a(name, target).setScorePoints(value);
        }

        void join(UUID owner, String name) {
            Assert.assertFalse(owners.join(this, owner, name));
        }

        Map<String, Integer> row(String name) {
            Map<String, Integer> values = new HashMap<>();
            for (Score score : func_96510_d(name).values()) {
                Assert.assertEquals(name, score.getPlayerName());
                values.put(
                    score.func_96645_d()
                        .getName(),
                    score.getScorePoints());
            }
            return values;
        }

        NBTTagCompound save() {
            NBTTagCompound root = new NBTTagCompound();
            ScoreboardSaveData data = new ScoreboardSaveData();
            data.func_96499_a(this);
            data.writeToNBT(root);
            owners.write(this, root);
            return root;
        }

        static Board load(NBTTagCompound root) {
            Board result = new Board();
            ScoreboardSaveData data = new ScoreboardSaveData();
            data.readFromNBT(root);
            data.func_96499_a(result);
            result.owners.read(result, root);
            result.updates.clear();
            return result;
        }
    }

    @Test
    public void switchesClearTheWholeRowBeforePublishingValuesIncludingZero() {
        Board board = new Board();
        board.set(A, "Twin", "Points", 0);
        board.set(A, "Twin", "Debt", -5);
        board.join(B, "Twin");
        Assert.assertTrue(
            board.row("Twin")
                .isEmpty());
        board.set(B, "Twin", "Points", 19);
        board = Board.load(board.save());
        board.join(A, "Twin");
        Assert.assertEquals("clear Twin", board.updates.get(0));
        Assert.assertTrue(board.updates.containsAll(Arrays.asList("Twin Points 0", "Twin Debt -5")));
        Assert.assertEquals(3, board.updates.size());
        board.join(A, "Twin");
        Assert.assertEquals(3, board.updates.size());
        board.func_96515_c("Twin");
        board = Board.load(board.save());
        board.join(B, "Twin");
        Assert.assertEquals(
            Integer.valueOf(19),
            board.row("Twin")
                .get("Points"));
        board.join(A, "Twin");
        Assert.assertTrue(
            board.row("Twin")
                .isEmpty());
    }

    @Test
    public void renameCanDisplaceAnotherOwnerAndOfflineEditsFollowTheVisibleRow() {
        Board board = new Board();
        board.set(A, "Old", "Kills", 2);
        board.set(B, "New", "Kills", 8);
        board = Board.load(board.save());
        board.func_96529_a("Old", board.getObjective("Kills"))
            .increseScore(1);
        board.join(A, "New");
        Assert.assertTrue(
            board.row("Old")
                .isEmpty());
        Assert.assertEquals(
            Integer.valueOf(3),
            board.row("New")
                .get("Kills"));
        board.join(B, "Old");
        Assert.assertEquals(
            Integer.valueOf(8),
            board.row("Old")
                .get("Kills"));
        Assert.assertEquals(
            Integer.valueOf(3),
            board.row("New")
                .get("Kills"));
    }

    @Test
    public void deletingAnObjectiveClearsOnlyThatColumnIncludingDisplacedScores() {
        Board board = new Board();
        board.set(A, "Twin", "Delete", 1);
        board.set(A, "Twin", "Keep", 2);
        board.join(B, "Twin");
        board.set(B, "Twin", "Delete", 3);
        board.func_96519_k(board.getObjective("Delete"));
        board.addScoreObjective("Delete", IScoreObjectiveCriteria.field_96641_b);
        board = Board.load(board.save());
        board.join(A, "Twin");
        Assert.assertEquals(
            1,
            board.row("Twin")
                .size());
        Assert.assertEquals(
            Integer.valueOf(2),
            board.row("Twin")
                .get("Keep"));
        board.join(B, "Twin");
        Assert.assertTrue(
            board.row("Twin")
                .isEmpty());
    }

    @Test
    public void unownedScoresAreHeldOnFirstUseAndOtherLabelsStayVanilla() {
        Board board = new Board();
        board.set(null, "Twin", "Points", 44);
        board.set(null, "#clock", "Points", 12);
        Assert.assertFalse(
            board.save()
                .hasKey(KEY));
        board = Board.load(board.save());
        Assert.assertTrue(board.owners.join(board, A, "Twin"));
        board.join(B, "Twin");
        Assert.assertTrue(
            board.row("Twin")
                .isEmpty());
        board = Board.load(board.save());
        Assert.assertEquals(
            Integer.valueOf(12),
            board.row("#clock")
                .get("Points"));
        NBTTagList rows = board.save()
            .getTagList(KEY, 10);
        Assert.assertEquals(1, rows.tagCount());
        Assert.assertEquals(
            "Twin",
            rows.getCompoundTagAt(0)
                .getString("Name"));
        Assert.assertEquals(
            44,
            rows.getCompoundTagAt(0)
                .getCompoundTag("Scores")
                .getInteger("Points"));
        board.func_96519_k(board.getObjective("Points"));
        Assert.assertFalse(
            board.save()
                .hasKey(KEY));
    }

    @Test
    public void seededSwitchesMatchIndependentPerProfileValues() {
        Board board = new Board();
        Map<UUID, Map<String, Integer>> model = new HashMap<>();
        Random random = new Random(67);
        for (int step = 0; step < 5000; step++) {
            UUID owner = new UUID(0, random.nextInt(8));
            String name = "Player" + random.nextInt(3);
            String objective = "Score" + random.nextInt(4);
            Map<String, Integer> expected = model.computeIfAbsent(owner, key -> new HashMap<>());
            board.join(owner, name);
            Assert.assertEquals("before step " + step, expected, board.row(name));
            switch (random.nextInt(6)) {
                case 0:
                    board = Board.load(board.save());
                    break;
                case 1:
                    board.func_96515_c(name);
                    expected.clear();
                    break;
                case 2:
                    if (board.getObjective(objective) != null) board.func_96519_k(board.getObjective(objective));
                    for (Map<String, Integer> values : model.values()) values.remove(objective);
                    break;
                default:
                    int score = random.nextInt(7) - 3;
                    board.set(owner, name, objective, score);
                    expected.put(objective, score);
            }
            Assert.assertEquals("after step " + step, expected, board.row(name));
        }
    }
}
