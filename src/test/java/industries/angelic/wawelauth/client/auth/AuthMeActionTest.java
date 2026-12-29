package industries.angelic.wawelauth.client.auth;

import java.util.Arrays;

import org.junit.Assert;
import org.junit.Test;

public class AuthMeActionTest {

    @Test
    public void fixedCommandsAndLeadingZeroes() {
        Assert.assertEquals("/login example", AuthMeAction.LOGIN.message("example", ""));
        Assert.assertEquals("/register example example", AuthMeAction.REGISTER.message("example", "example"));
        Assert.assertEquals("/totp code 007012", AuthMeAction.CODE.message("007012", ""));
        for (String code : Arrays.asList("123", "1234567", "123 45", "12ab56", "０１２３４５"))
            Assert.assertNotNull(AuthMeAction.CODE.error(code, ""));
    }

    @Test
    public void requireConfirmationAndAnUnambiguousSingleArgument() {
        Assert.assertNotNull(AuthMeAction.REGISTER.error("a", "b"));
        for (String value : Arrays.asList("", "two words", "a\rb", "a\nb", "a\tb", "\u00a7a", "a\u00a0b")) {
            Assert.assertNotNull(AuthMeAction.LOGIN.error(value, ""));
            Assert.assertNotNull(AuthMeAction.REGISTER.error(value, value));
        }
    }

    @Test
    public void neverAllowMinecraftToTruncateTheMessage() {
        char[] buffer = new char[94];
        Arrays.fill(buffer, 'a');
        String value = new String(buffer);
        Assert.assertEquals(
            100,
            AuthMeAction.LOGIN.message(value.substring(1), "")
                .length());
        Assert.assertNotNull(AuthMeAction.LOGIN.error(value, ""));
        String max = value.substring(0, 44);
        Assert.assertEquals(
            99,
            AuthMeAction.REGISTER.message(max, max)
                .length());
        Assert.assertNotNull(AuthMeAction.REGISTER.error(max + "a", max + "a"));
    }
}
