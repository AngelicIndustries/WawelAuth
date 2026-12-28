package industries.angelic.wawelauth.core;

import java.util.Collections;
import java.util.List;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.core.ServerPatchPlan.Hook;

public class ServerPatchPlanTest {

    private static final String GAME = "1.7.10";
    private static final String FORGE = "10.13.4.1614";

    @Test
    public void onlyTheChosenWorkerAndStatusHandlerAreInstalled() {
        for (ServerPatchPlan plan : ServerPatchPlan.values()) {
            boolean fork = plan == ServerPatchPlan.CRUCIBLE;
            Assert.assertSame(plan, ServerPatchPlan.resolve(GAME, FORGE, fork, fork ? ServerPatchPlan.DEV_286 : null));
            List<String> base = Collections.singletonList("unrelated");
            List<String> mixins = plan.install(base);
            Assert.assertEquals("unrelated", mixins.get(0));
            Assert.assertEquals(1, base.size());
            Assert.assertEquals(!fork, mixins.contains(Hook.FORGE_LOGIN.mixin));
            Assert.assertEquals(fork, mixins.contains(Hook.CRUCIBLE_LOGIN.mixin));
            Assert.assertEquals(fork, mixins.contains(Hook.CRUCIBLE_STATUS.mixin));
            for (Hook common : new Hook[] { Hook.SCORE_CREATE, Hook.TEAMS, Hook.TEAM_SYNC, Hook.TEAM_SAVE }) {
                Assert.assertEquals(1, Collections.frequency(mixins, common.mixin));
            }
            for (Hook existing : Hook.values()) {
                Assert.assertThrows(
                    IllegalStateException.class,
                    () -> plan.install(Collections.singletonList(existing.mixin)));
            }
        }
    }

    @Test
    public void staleOrContradictoryEvidenceCannotFallBackToForge() {
        reject("1.7.2", FORGE, false, null);
        reject(GAME, "10.13.4.1558", false, null);
        reject(GAME, FORGE, true, null);
        reject(GAME, FORGE, false, ServerPatchPlan.DEV_286);
        reject(GAME, FORGE, true, "repacked");
        reject("1.12.2", FORGE, true, ServerPatchPlan.DEV_286);
    }

    private static void reject(String game, String forge, boolean bukkit, String digest) {
        IllegalStateException failure = Assert
            .assertThrows(IllegalStateException.class, () -> ServerPatchPlan.resolve(game, forge, bukkit, digest));
        Assert.assertTrue(
            failure.getMessage()
                .contains("login.verify"));
        Assert.assertTrue(
            failure.getMessage()
                .contains(forge));
    }

    @Test
    public void selectionCannotSubstituteForApplication() {
        ClassLoader missing = new ClassLoader(null) {};
        for (Hook hook : Hook.values()) {
            IllegalStateException absent = Assert.assertThrows(IllegalStateException.class, () -> hook.verify(missing));
            Assert.assertTrue(
                absent.getMessage()
                    .contains(hook.target));
            Assert.assertTrue(absent.getCause() instanceof ClassNotFoundException);
        }
        // JUnit has untransformed vanilla targets on its class path.
        IllegalStateException untouched = Assert
            .assertThrows(IllegalStateException.class, () -> Hook.TEAMS.verify(getClass().getClassLoader()));
        Assert.assertTrue(
            untouched.getMessage()
                .contains(Hook.TEAMS.mixin));
    }
}
