package industries.angelic.wawelauth.client.picker;

import java.util.Collections;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.client.picker.ServerSignIns.Mode;

public class ServerSignInsTest {

    private static final String HOST = "play.example.org:25566";
    private static final String UUID = "1ac9acfa-cbcd-436c-8d09-fae1b3a416ae";
    private static final String JOHN = ServerSignIns.profile(2, UUID, "John");

    @Test
    public void serverAndActiveProfileAreIndependent() {
        String other = ServerSignIns.profile(3, UUID, "John");
        String launcher = ServerSignIns.profile(-1, UUID, "John");
        ServerSignIns one = ServerSignIns.EMPTY.with(HOST, JOHN, Mode.AUTHME);
        ServerSignIns two = one.with(HOST, launcher, Mode.REGISTER);
        Assert.assertEquals(Mode.AUTO, one.mode(launcher, null));
        Assert.assertEquals(Mode.REGISTER, two.mode(launcher, null));
        Assert.assertEquals(Mode.AUTHME, two.mode(JOHN, null));
        Assert.assertEquals(Mode.AUTO, two.mode(other, null));
        Assert.assertEquals(Mode.AUTO, two.mode(ServerSignIns.profile(2, UUID, "Renamed"), null));
        Assert.assertSame(two, two.forAddress(" PLAY.example.org:25566 "));
        Assert.assertSame(ServerSignIns.EMPTY, two.forAddress("play.example.org"));
        Assert.assertSame(ServerSignIns.EMPTY, two.forAddress("play.example.org:25567"));
        Assert.assertEquals(
            Mode.REGISTER,
            two.retainAccounts(Collections.emptySet())
                .mode(launcher, null));
        Assert.assertEquals(
            Mode.AUTO,
            two.retainAccounts(Collections.emptySet())
                .mode(JOHN, null));
    }

    @Test
    public void oldManualRemindersAndExplicitRemoval() {
        Assert.assertEquals(Mode.SIGN_IN, ServerSignIns.EMPTY.mode(JOHN, ManualServerLogin.SIGN_IN.bind(HOST)));
        Assert.assertEquals(Mode.REGISTER, ServerSignIns.EMPTY.mode(JOHN, ManualServerLogin.REGISTER.bind(HOST)));
        ServerSignIns active = ServerSignIns.EMPTY.with(HOST, JOHN, Mode.OFF.next());
        Assert.assertEquals(Mode.AUTHME, active.mode(JOHN, null));
        Assert.assertNull(Mode.AUTHME.reminder(HOST));
        ServerSignIns disabled = active.with(HOST, JOHN, Mode.AUTO.next());
        Assert.assertEquals(Mode.OFF, disabled.mode(JOHN, null));
        Assert.assertNull(Mode.AUTO.reminder(HOST));
        Assert.assertSame(ServerSignIns.EMPTY, disabled.with(HOST, JOHN, Mode.AUTO));
        Assert.assertEquals(Mode.OFF, Mode.parse("custom"));
    }
}
