package industries.angelic.wawelauth.core;

import java.util.Collections;
import java.util.List;

import org.junit.Assert;
import org.junit.Test;

public class NetworkMixinsTest {

    @Test
    public void angelLibOwnsBothTransportsWithoutDisplacingTheCrucibleFix() {
        for (ServerPatchPlan plan : ServerPatchPlan.values()) {
            List<String> base = plan.install(Collections.emptyList());
            Assert.assertEquals(base, NetworkMixins.select(base, true, false));
        }
        Assert.assertTrue(
            NetworkMixins.select(Collections.emptyList(), true, true)
                .isEmpty());
    }

    @Test
    public void standaloneDedicatedServersUseExactlyOneStatusReplyHook() {
        for (ServerPatchPlan plan : ServerPatchPlan.values()) {
            List<String> mixins = NetworkMixins.select(plan.install(Collections.emptyList()), false, false);
            Assert.assertEquals(plan == ServerPatchPlan.FORGE, mixins.contains("network.MixinStatusServer"));
            Assert.assertEquals(
                plan == ServerPatchPlan.CRUCIBLE,
                mixins.contains(ServerPatchPlan.Hook.CRUCIBLE_STATUS.mixin));
            Assert.assertTrue(mixins.contains("network.MixinGamePort"));
            Assert.assertTrue(mixins.contains("network.MixinStatusSerializer"));
            Assert.assertFalse(mixins.contains("network.MixinClientStatus"));
            Assert.assertFalse(mixins.contains("network.MixinServerPinger"));
        }
    }

    @Test
    public void clientProvidesLanMetadataWithoutHostingHttp() {
        List<String> mixins = NetworkMixins.select(Collections.emptyList(), false, true);
        Assert.assertTrue(mixins.contains("network.MixinServerPinger"));
        Assert.assertTrue(mixins.contains("network.MixinClientStatus"));
        Assert.assertTrue(mixins.contains("network.MixinStatusServer"));
        Assert.assertFalse(mixins.contains("network.MixinGamePort"));
    }
}
