package industries.angelic.wawelauth.client.auth;

import java.util.Arrays;

import org.junit.Assert;
import org.junit.Test;

public class PluginActionTest {

    @Test
    public void fixedCommandsAndLeadingZeroes() {
        Assert.assertEquals("/login example", PluginAction.LOGIN.message(LoginPlugin.AUTHME, "example", ""));
        Assert.assertEquals(
            "/register example example",
            PluginAction.REGISTER.message(LoginPlugin.AUTHME, "example", "example"));
        Assert.assertEquals("/totp code 007012", PluginAction.CODE.message(LoginPlugin.AUTHME, "007012", ""));
        for (String code : Arrays.asList("123", "1234567", "123 45", "12ab56", "０１２３４５"))
            Assert.assertNotNull(PluginAction.CODE.error(code, ""));
    }

    @Test
    public void requireConfirmationAndAnUnambiguousSingleArgument() {
        Assert.assertNotNull(PluginAction.REGISTER.error("a", "b"));
        for (String value : Arrays.asList("", "two words", "a\rb", "a\nb", "a\tb", "\u00a7a", "a\u00a0b")) {
            Assert.assertNotNull(PluginAction.LOGIN.error(value, ""));
            Assert.assertNotNull(PluginAction.REGISTER.error(value, value));
        }
    }

    @Test
    public void neverAllowMinecraftToTruncateTheMessage() {
        char[] buffer = new char[94];
        Arrays.fill(buffer, 'a');
        String value = new String(buffer);
        Assert.assertEquals(
            100,
            PluginAction.LOGIN.message(LoginPlugin.AUTHME, value.substring(1), "")
                .length());
        Assert.assertNotNull(PluginAction.LOGIN.error(value, ""));
        String max = value.substring(0, 44);
        Assert.assertEquals(
            99,
            PluginAction.REGISTER.message(LoginPlugin.AUTHME, max, max)
                .length());
        Assert.assertNotNull(PluginAction.REGISTER.error(max + "a", max + "a"));
    }
}
