package industries.angelic.wawelauth.client.picker;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.wawelclient.data.AccountStatus;

public class ServerLoginBindingTest {

    private static final String FIRST = "play.example.org";
    private static final String SECOND = "play.example.org:25566";

    @Test
    public void manualRemindersAreOptInAndCanBeRemoved() {
        ManualServerLogin choice = ManualServerLogin.current(null, FIRST);
        Assert.assertEquals(ManualServerLogin.OFF, choice);
        choice = choice.next();
        ServerLoginBinding signIn = choice.bind(FIRST);
        Assert.assertEquals("manual", signIn.integration);
        Assert.assertNull(signIn.hint);
        Assert.assertEquals("wawelauth.server_login.sign_in", signIn.reminderKey);
        choice = choice.next();
        ServerLoginBinding register = choice.bind(FIRST);
        Assert.assertEquals("register", register.hint);
        Assert.assertEquals("wawelauth.server_login.register", register.reminderKey);
        Assert.assertNull(
            choice.next()
                .bind(FIRST));
    }

    @Test
    public void neverInheritAcrossPortsSubdomainsOrMissingAddresses() {
        ServerLoginBinding binding = ManualServerLogin.SIGN_IN.bind(" Play.Example.ORG ");
        Assert.assertTrue(binding.matches(FIRST));
        for (String address : Arrays.asList(
            null,
            "",
            "example.org",
            "sub.play.example.org",
            FIRST + ".",
            FIRST + ":25565",
            SECOND,
            "play.example.org.other")) {
            Assert.assertEquals(ManualServerLogin.OFF, ManualServerLogin.current(binding, address));
        }
        Assert.assertNull(ManualServerLogin.SIGN_IN.bind(null));
        Assert.assertNull(ManualServerLogin.REGISTER.bind("  "));
        Assert.assertFalse(
            ManualServerLogin.REGISTER.bind("[::1]:25565")
                .matches("[::1]:25566"));
    }

    @Test
    public void aDifferentIntegrationOrUnrecognizedHintCannotSelectARealReminder() {
        ServerLoginBinding.Provider fixture = new ServerLoginBinding.Provider(
            "fixture",
            hint -> "register".equals(hint) ? "fixture.instructions" : null);
        ServerLoginBinding step = fixture.bind(FIRST, "register");
        Assert.assertEquals("fixture.instructions", step.reminderKey);
        Assert.assertEquals(ManualServerLogin.OFF, ManualServerLogin.current(step, FIRST));
        Assert.assertNull(ManualServerLogin.PROVIDER.restore(step.integration, step.target, step.hint));
        Assert.assertNull(fixture.restore("manual", FIRST, "register"));
        Assert.assertNull(fixture.bind(FIRST, null));
        Assert.assertNull(ManualServerLogin.PROVIDER.bind(FIRST, "unknown"));
    }

    @Test
    public void oneGameAccountKeepsIndependentChoicesOnTwoNetworks() {
        AccountPicker.Row player = new AccountPicker.Row(27, "Alpha", "Alpha", null, "Player", AccountStatus.VALID);
        ServerLoginBinding first = ManualServerLogin.REGISTER.bind(FIRST);
        ServerLoginBinding second = ManualServerLogin.SIGN_IN.bind(SECOND);
        for (ServerLoginBinding binding : Arrays.asList(first, second, first)) {
            AccountPicker picker = new AccountPicker(AccountPicker.Target.JOIN, 27, Collections.singletonList(player));
            Assert.assertEquals(
                binding == first ? ManualServerLogin.REGISTER : ManualServerLogin.SIGN_IN,
                ManualServerLogin.current(binding, binding.target));
            Assert.assertEquals(AccountPicker.Effect.SAVE_AND_JOIN, picker.select(player, player, 27, false));
            Assert.assertEquals(27, picker.selectedId);
        }
    }
}
