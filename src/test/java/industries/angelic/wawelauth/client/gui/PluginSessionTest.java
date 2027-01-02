package industries.angelic.wawelauth.client.gui;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.client.auth.PluginAction;
import industries.angelic.wawelauth.client.gui.PluginSession.Reply;
import industries.angelic.wawelauth.client.picker.ServerLoginBinding.Assistance;

public class PluginSessionTest {

    @Test
    public void onlyTheLimboShortcutSurvivesSwitchingBackends() {
        var first = new PluginSession(0, Assistance.AUTO, false);
        Assert.assertFalse(first.hasForm());
        Assert.assertFalse(first.canManage());
        first.prompts.receive("LimboAuth >> Please, login using /login <password>, you have 3 attempts.", 1);
        Assert.assertTrue(first.hasForm());
        Assert.assertEquals(java.util.Collections.singletonList(PluginPause.LOGIN), PluginPause.buttons(first));
        Assert.assertFalse(first.canManage());
        first.prompts.receive("LimboAuth >> Successfully logged in!", 2);
        Assert.assertTrue(first.canManage());
        Assert.assertFalse(PluginPause.LOGIN.available(first));
        Assert.assertEquals(
            java.util.Arrays.asList(PluginPause.LIMBO_FACTOR, PluginPause.LIMBO_LOGOUT),
            PluginPause.buttons(first));
        Assert.assertFalse(first.hasForm());
        var next = new PluginSession(3, Assistance.AUTO, first.hasLimboTools());
        Assert.assertTrue(next.canManage());
        Assert.assertFalse(next.prompts.completedLimboLogin());
        Assert.assertNull(next.prompts.plugin());
        Assert.assertFalse(new PluginSession(3, Assistance.AUTHME, true).canManage());
    }

    @Test
    public void explicitAuthMeStillNeedsALoginBeforeACode() {
        var session = new PluginSession(0, Assistance.AUTHME, false);
        Assert.assertTrue(session.hasForm());
        var prompts = session.prompts;
        String code = "Please submit your two-factor authentication code with /2fa code <code>";
        prompts.receive(code, 1);
        Assert.assertNull(prompts.suggestion());
        prompts.submitted(PluginAction.LOGIN, 2);
        Assert.assertEquals(Reply.WAIT, PluginSession.reply(prompts, PluginAction.LOGIN, 3));
        prompts.receive(code, 4);
        Assert.assertEquals(Reply.CODE, PluginSession.reply(prompts, PluginAction.LOGIN, 5));
        prompts.submitted(PluginAction.CODE, 6);
        prompts.receive("Invalid code!", 7);
        Assert.assertEquals(Reply.REJECTED, PluginSession.reply(prompts, PluginAction.CODE, 8));
        prompts.submitted(PluginAction.CODE, 9);
        Assert.assertEquals(Reply.CLOSE, PluginSession.reply(prompts, PluginAction.CODE, 5010));
        Assert.assertFalse(prompts.canLogOut());
    }
}
