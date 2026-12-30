package industries.angelic.wawelauth.client.auth;

import org.junit.Assert;
import org.junit.Test;

public class LimboAuthPromptsTest {

    private static final String LOGIN = "LimboAuth >> Please, login using /login <password>, you have 3 attempts.";
    private static final String REGISTER = "LimboAuth >> Please, register using /register <password> <repeat password>";
    private static final String CODE = "LimboAuth >> Please, enter your 2FA key using /2fa <key>";
    private static final String AUTHME = "Please, login with the command: /login <password>";

    @Test
    public void matchesWholeStockPromptsOnly() {
        PluginPrompts p = new PluginPrompts(0);
        for (String chat : new String[] { "<WaAlpha> " + LOGIN, LOGIN + "!", LOGIN.replace("3", "zero"),
            LOGIN.replace("3", "0"), LOGIN.replace("/login", "/other"), REGISTER + "\n", CODE,
            "LimboAuth >> Successfully logged in!", "LimboAuth >> Successfully registered!" }) {
            p.receive(chat, 1);
            Assert.assertNull(p.plugin());
            Assert.assertNull(p.take(2));
        }
        p.receive(LOGIN.replace("3", "12"), 3);
        Assert.assertEquals(PluginAction.LOGIN, p.take(4));
        Assert.assertEquals(LoginPlugin.LIMBOAUTH, p.plugin());
        Assert.assertFalse(p.canSwitchAction());
        p.receive(REGISTER, 40000);
        Assert.assertNull(p.take(40001));
    }

    @Test
    public void registrationFailureCanBeCorrectedAndSuccessDoesNotOfferAuthMeLogout() {
        PluginPrompts p = new PluginPrompts(0);
        p.receive(REGISTER, 1);
        Assert.assertEquals(PluginAction.REGISTER, p.take(2));
        p.submitted(PluginAction.REGISTER, 3);
        p.receive("LimboAuth >> You entered a too short password, use a different one!", 4);
        Assert.assertEquals("wawelauth.gui.plugin_login.password_length", p.errorKey());
        p.submitted(PluginAction.REGISTER, 7000);
        p.receive("LimboAuth >> Successfully registered!", 7001);
        Assert.assertFalse(p.waiting(7002));
        Assert.assertNull(p.suggestion());
        Assert.assertFalse(p.canLogOut());
    }

    @Test
    public void codeIsScopedToTheExactPluginAndLogin() {
        PluginPrompts p = new PluginPrompts(0);
        p.receive(LOGIN, 1);
        p.take(2);
        p.receive(CODE, 3);
        Assert.assertEquals(PluginAction.LOGIN, p.suggestion());
        p.submitted(PluginAction.LOGIN, 4);
        p.receive("Please submit your two-factor authentication code with /2fa code <code>", 5);
        Assert.assertTrue(p.waiting(6));
        p.receive(CODE, 5004);
        Assert.assertEquals(PluginAction.LOGIN, p.suggestion());
        p.submitted(PluginAction.LOGIN, 8000);
        p.receive(CODE, 8001);
        Assert.assertEquals(PluginAction.CODE, p.suggestion());
        Assert.assertEquals("/2fa 007012", PluginAction.CODE.message(p.plugin(), "007012", ""));
        p.submitted(PluginAction.CODE, 8002);
        p.receive("LimboAuth >> Please wait before next usage!", 8003);
        Assert.assertEquals("wawelauth.gui.plugin_login.wait_retry", p.errorKey());
        p.submitted(PluginAction.CODE, 15000);
        p.receive(CODE, 15001);
        Assert.assertEquals("wawelauth.gui.plugin_login.wrong_code", p.errorKey());
        p.submitted(PluginAction.CODE, 21000);
        p.receive("LimboAuth >> Successfully logged in!", 21001);
        Assert.assertFalse(p.canLogOut());
        Assert.assertNull(p.suggestion());
        Assert.assertNull(p.take(21002));
    }

    @Test
    public void onlyTheMatchingLoginReplyCanRejectAPassword() {
        PluginPrompts p = new PluginPrompts(0);
        p.receive(LOGIN, 1);
        p.take(2);
        p.submitted(PluginAction.LOGIN, 3);
        String wrong = "LimboAuth >> You've entered the wrong password, you have 2 attempts left.";
        p.receive("Wrong password!", 4);
        p.receive(wrong + " extra", 5);
        Assert.assertTrue(p.waiting(6));
        p.receive(wrong, 7);
        Assert.assertEquals("wawelauth.gui.plugin_login.wrong_password", p.errorKey());
        Assert.assertEquals(PluginAction.LOGIN, p.suggestion());
        Assert.assertNull(p.take(8));
    }

    @Test
    public void anotherDialectCannotChangeTheForm() {
        PluginPrompts p = new PluginPrompts(0);
        p.receive(AUTHME, 1);
        p.receive(REGISTER, 2);
        Assert.assertEquals(PluginAction.LOGIN, p.take(3));
        Assert.assertEquals(LoginPlugin.AUTHME, p.plugin());
        Assert.assertTrue(p.canSwitchAction());
        PluginPrompts manual = new PluginPrompts(0, true);
        manual.receive(LOGIN, 1);
        Assert.assertNull(manual.take(2));
        Assert.assertEquals(LoginPlugin.AUTHME, manual.plugin());
    }
}
