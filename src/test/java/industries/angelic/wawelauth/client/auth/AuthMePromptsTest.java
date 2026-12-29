package industries.angelic.wawelauth.client.auth;

import org.junit.Assert;
import org.junit.Test;

public class AuthMePromptsTest {

    private static final String LOGIN = "Please, login with the command: /login <password>";
    private static final String REGISTER = "Please, register to the server with the command: /register <password> <ConfirmPassword>";

    @Test
    public void onlyWholePromptsSelectAForm() {
        AuthMePrompts prompts = new AuthMePrompts(0);
        for (String chat : new String[] { null, "/login", "<Player> " + LOGIN, LOGIN + "\n", "Please use /register",
            LOGIN + " /other", LOGIN.replace("/login", "/other"), "Logged out successfully!" }) {
            prompts.receive(chat, 100);
            Assert.assertNull(prompts.suggestion());
            Assert.assertNull(prompts.take(200));
        }
        prompts.receive(REGISTER, 300);
        Assert.assertEquals(AuthMeAction.REGISTER, prompts.take(400));
        prompts.receive(REGISTER, 5300);
        Assert.assertNull(prompts.take(5400));
        Assert.assertEquals(AuthMeAction.REGISTER, prompts.suggestion());
        prompts.receive(LOGIN, 5800);
        Assert.assertEquals(AuthMeAction.LOGIN, prompts.take(5900));
    }

    @Test
    public void restorationCancelsEvenAQueuedPromptAndLogoutNeedsAFreshRequest() {
        AuthMePrompts prompts = new AuthMePrompts(0);
        prompts.receive(LOGIN, 1);
        prompts.receive("Logged-in due to Session Reconnection.", 2);
        prompts.receive(LOGIN, 3);
        Assert.assertNull(prompts.take(4));
        prompts.receive("Logged out successfully!", 90000);
        Assert.assertNull(prompts.take(90001));
        prompts.receive(LOGIN, 92000);
        Assert.assertEquals(AuthMeAction.LOGIN, prompts.take(92001));
        Assert.assertNull(prompts.take(92002));
    }

    @Test
    public void expiredRequestsStayQuietAndReconnectStartsFresh() {
        AuthMePrompts prompts = new AuthMePrompts(0);
        prompts.receive(LOGIN, 100);
        Assert.assertNull(prompts.take(6000));
        Assert.assertEquals(AuthMeAction.LOGIN, prompts.suggestion());
        prompts.receive(REGISTER, 60000);
        Assert.assertNull(prompts.take(60001));
        AuthMePrompts next = new AuthMePrompts(60000);
        Assert.assertNull(next.suggestion());
        next.receive(LOGIN, 60001);
        Assert.assertEquals(AuthMeAction.LOGIN, next.take(60002));
    }

    @Test
    public void serverLanguageDoesNotDependOnTheGameLocale() {
        for (String chat : new String[] { "Pour vous connecter, utilisez \"/login <MotDePasse>\"",
            "[玩家系统] 请输入“/login <密码>”以登录", "Proszę się zalogować przy użyciu /login <hasło>",
            "Bitte logge dich ein mit \"/login <passwort>\"" }) {
            AuthMePrompts prompts = new AuthMePrompts(0);
            prompts.receive(chat, 1);
            Assert.assertEquals(AuthMeAction.LOGIN, prompts.take(2));
        }
    }

    private static final String LENGTH = "Your password is too short or too long! Please try with another one!";

    @Test
    public void registrationCanRetryPastTheJoinWindow() {
        AuthMePrompts prompts = new AuthMePrompts(0);
        prompts.receive(REGISTER, 50);
        Assert.assertEquals(AuthMeAction.REGISTER, prompts.take(100));
        prompts.submitted(AuthMeAction.REGISTER, 90000);
        prompts.receive(REGISTER, 90100);
        Assert.assertTrue(prompts.waiting(90100));
        prompts.receive(LENGTH, 90200);
        prompts.receive(REGISTER, 90300);
        Assert.assertFalse(prompts.waiting(90300));
        Assert.assertEquals("wawelauth.gui.authme.password_length", prompts.errorKey());
        Assert.assertNull(prompts.take(90300));
        prompts.submitted(AuthMeAction.REGISTER, 95000);
        Assert.assertNull(prompts.errorKey());
        prompts.receive("Successfully registered!", 95100);
        Assert.assertFalse(prompts.waiting(95100));
        Assert.assertNull(prompts.errorKey());
        prompts.receive(LOGIN, 96000);
        Assert.assertEquals(AuthMeAction.LOGIN, prompts.take(96000));
    }

    @Test
    public void onlyRelevantRepliesAffectAnActiveSubmission() {
        AuthMePrompts prompts = new AuthMePrompts(0);
        prompts.receive(LENGTH, 100);
        Assert.assertNull(prompts.errorKey());
        prompts.submitted(AuthMeAction.LOGIN, 200);
        prompts.receive(LENGTH, 300);
        prompts.receive("<Player> Wrong password!", 400);
        prompts.receive("Wrong password! /login", 500);
        Assert.assertTrue(prompts.waiting(500));
        prompts.receive("Wrong password!", 600);
        Assert.assertFalse(prompts.waiting(600));
        Assert.assertEquals("wawelauth.gui.authme.wrong_password", prompts.errorKey());
        prompts.submitted(AuthMeAction.LOGIN, 700);
        prompts.receive("Successful login!", 800);
        Assert.assertFalse(prompts.waiting(800));
        Assert.assertNull(prompts.errorKey());
    }

    @Test
    public void cancelAndTimeoutDoNotReopenTheForm() {
        AuthMePrompts prompts = new AuthMePrompts(0);
        prompts.submitted(AuthMeAction.REGISTER, 100);
        prompts.clearSubmission();
        prompts.receive(LENGTH, 200);
        Assert.assertNull(prompts.errorKey());
        prompts.submitted(AuthMeAction.REGISTER, 300);
        prompts.receive("Unrecognized response", 400);
        Assert.assertTrue(prompts.waiting(400));
        prompts.receive(LENGTH, 5400);
        Assert.assertFalse(prompts.waiting(5400));
        Assert.assertNull(prompts.errorKey());
        Assert.assertNull(prompts.take(5400));
    }

    @Test
    public void localizedRejectionsUseClientLanguageKeys() {
        for (String message : new String[] { "Votre mot de passe est trop court ou trop long !",
            "Dein Passwort ist zu kurz oder zu lang!", "Twoje hasło jest za krótkie lub za długie! Spróbuj ponownie...",
            "[玩家系统] &你的密码没有达到要求！" }) {
            Assert.assertEquals(
                "wawelauth.gui.authme.password_length",
                AuthMeRejection.match(AuthMeAction.REGISTER, message));
        }
    }

    @Test
    public void genericSuccessIsNotPluginDetection() {
        for (String text : new String[] { "Successful login!", "Successfully registered!", "You're already logged in!",
            "Erfolgreich eingeloggt!", "Connexion effectuée !" }) {
            AuthMePrompts automatic = new AuthMePrompts(0);
            automatic.receive(text, 1);
            Assert.assertFalse(automatic.canLogOut());
            Assert.assertNull(automatic.suggestion());
            Assert.assertNull(automatic.take(2));
            AuthMePrompts explicit = new AuthMePrompts(0, true);
            explicit.receive(text, 1);
            Assert.assertTrue(explicit.canLogOut());
        }
        AuthMePrompts prompts = new AuthMePrompts(0);
        prompts.receive("Logged-in due to Session Reconnection.", 60000);
        Assert.assertFalse(prompts.canLogOut());
        prompts.submitted(AuthMeAction.LOGIN, 61000);
        prompts.receive("Successfully registered!", 61100);
        Assert.assertFalse(prompts.canLogOut());
        prompts.receive("Successful login!", 70000);
        Assert.assertFalse(prompts.canLogOut());
    }

    @Test
    public void logoutIsManualAndScopedToTheSession() {
        for (String message : new String[] { "Successfully registered!", "Successful login!",
            "Logged-in due to Session Reconnection." }) {
            AuthMePrompts prompts = new AuthMePrompts(0);
            Assert.assertFalse(prompts.canLogOut());
            if (message.equals("Successful login!")) prompts.receive(LOGIN, 10);
            if (message.equals("Successfully registered!")) prompts.receive(REGISTER, 10);
            prompts.receive(message, 100);
            Assert.assertTrue(prompts.canLogOut());
            Assert.assertNull(prompts.take(101));
            Assert.assertNull(prompts.suggestion());
            prompts.receive("Logged out successfully!", 80000);
            Assert.assertFalse(prompts.canLogOut());
            Assert.assertNull(prompts.take(80001));
            prompts.receive(LOGIN, 81000);
            Assert.assertEquals(AuthMeAction.LOGIN, prompts.take(81001));
        }
    }

    @Test
    public void registrationCanBeFollowedByMandatoryLogin() {
        AuthMePrompts prompts = new AuthMePrompts(0);
        prompts.submitted(AuthMeAction.REGISTER, 49900);
        prompts.receive("Successfully registered!", 50000);
        prompts.receive(LOGIN, 50010);
        Assert.assertFalse(prompts.canLogOut());
        Assert.assertEquals(AuthMeAction.LOGIN, prompts.take(50011));
    }

    private static final String CHALLENGE = "Please submit your two-factor authentication code with /2fa code <code>";

    @Test
    public void codeRequiresAnExactChallengeInTheLoginReplyWindow() {
        AuthMePrompts prompts = new AuthMePrompts(0);
        prompts.receive(CHALLENGE, 100);
        Assert.assertNull(prompts.suggestion());
        prompts.submitted(AuthMeAction.REGISTER, 150);
        prompts.receive(CHALLENGE, 151);
        Assert.assertNull(prompts.suggestion());
        prompts.submitted(AuthMeAction.LOGIN, 200);
        prompts.receive("<Player> " + CHALLENGE, 201);
        prompts.receive("Please confirm your code with /2fa confirm <code>", 202);
        Assert.assertTrue(prompts.waiting(203));
        prompts.receive(CHALLENGE, 5500);
        Assert.assertNull(prompts.suggestion());
        prompts.submitted(AuthMeAction.LOGIN, 6000);
        prompts.clearSubmission();
        prompts.receive(CHALLENGE, 6001);
        Assert.assertNull(prompts.suggestion());
    }

    @Test
    public void codeIsASecondStepAndEndsWithLogin() {
        AuthMePrompts prompts = new AuthMePrompts(0);
        prompts.submitted(AuthMeAction.LOGIN, 90000);
        prompts.receive(CHALLENGE, 90001);
        Assert.assertFalse(prompts.waiting(90002));
        Assert.assertFalse(prompts.canLogOut());
        Assert.assertEquals(AuthMeAction.CODE, prompts.suggestion());
        Assert.assertNull(prompts.take(90003));
        prompts.submitted(AuthMeAction.CODE, 95000);
        prompts.receive("Invalid code!", 95001);
        Assert.assertEquals("wawelauth.gui.authme.wrong_code", prompts.errorKey());
        prompts.submitted(AuthMeAction.CODE, 96000);
        prompts.receive("Successful login!", 96001);
        Assert.assertTrue(prompts.canLogOut());
        Assert.assertNull(prompts.suggestion());
        Assert.assertNull(prompts.errorKey());
    }
}
