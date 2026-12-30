package industries.angelic.wawelauth.client.auth;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.client.auth.LimboAuthSetup.Action;

public class LimboAuthSetupTest {

    private static final String ENABLED = "LimboAuth >> Successfully enabled 2FA!";
    private static final String KEY = "LimboAuth >> Your 2FA token (Click to copy): ";
    private static final String EXAMPLE = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final String CODES = "LimboAuth >> Your recovery codes (Click to copy): ";
    private static final String SAMPLE = "abcd-1234-efgh-5678";

    @Test
    public void enrollmentIsExplicitOrderedAndTransient() {
        LimboAuthSetup flow = new LimboAuthSetup();
        Assert.assertFalse(flow.receive(ENABLED, 0));
        flow.submitted(Action.ENABLE, 10);
        Assert.assertFalse(flow.receive(KEY + EXAMPLE, 11));
        Assert.assertFalse(flow.receive("<player> " + ENABLED, 11));
        Assert.assertTrue(flow.receive(ENABLED, 12));
        Assert.assertTrue(flow.receive("LimboAuth >> Click here to open 2FA QR code in browser.", 13));
        Assert.assertFalse(flow.receive(KEY + EXAMPLE + "&issuer=other", 14));
        Assert.assertFalse(flow.receive(CODES + SAMPLE, 15));
        Assert.assertTrue(flow.receive(KEY + EXAMPLE, 16));
        Assert.assertFalse(flow.receive(KEY + EXAMPLE, 17));
        Assert.assertFalse(flow.receive(CODES + SAMPLE + ", /other", 18));
        Assert.assertTrue(flow.receive(CODES + SAMPLE + ", " + SAMPLE, 19));
        Assert.assertFalse(flow.waiting());
        Assert.assertEquals(EXAMPLE, flow.key());
        String[] recovery = flow.recovery();
        Assert.assertArrayEquals(new String[] { SAMPLE, SAMPLE }, recovery);
        flow.clear();
        Assert.assertArrayEquals(new String[2], recovery);
        Assert.assertNull(flow.recovery());
        Assert.assertNull(flow.key());
    }

    @Test
    public void lateOrIncompleteRepliesDoNotLoseAnAlreadyReceivedKey() {
        LimboAuthSetup flow = new LimboAuthSetup();
        flow.submitted(Action.ENABLE, 10);
        Assert.assertFalse(flow.receive(ENABLED, 10010));
        Assert.assertEquals("timeout", flow.result());
        flow.submitted(Action.ENABLE, 20000);
        flow.receive(ENABLED, 20001);
        flow.expire(30000);
        Assert.assertEquals("incomplete", flow.result());
        flow.submitted(Action.ENABLE, 40000);
        flow.receive(ENABLED, 40001);
        flow.receive(KEY + EXAMPLE, 40002);
        flow.expire(50000);
        Assert.assertFalse(flow.waiting());
        Assert.assertEquals(EXAMPLE, flow.key());
        Assert.assertNull(flow.recovery());
    }

    @Test
    public void actionsHaveSeparateFixedCommandsAndReplies() {
        Assert.assertEquals("/2fa enable example", Action.ENABLE.message("example"));
        Assert.assertEquals("/2fa disable 000007", Action.DISABLE.message("000007"));
        Assert.assertEquals("/destroysession", Action.LOGOUT.message(""));
        Assert.assertNotNull(Action.ENABLE.error("example arg"));
        Assert.assertNotNull(Action.ENABLE.error(new String(new char[89]).replace('\0', 'a')));
        Assert.assertNotNull(Action.DISABLE.error("12345"));
        LimboAuthSetup flow = new LimboAuthSetup();
        flow.submitted(Action.DISABLE, 10);
        Assert.assertFalse(flow.receive(ENABLED, 11));
        Assert.assertTrue(flow.receive("LimboAuth >> Wrong 2FA key!", 12));
        Assert.assertEquals("wrong_code", flow.result());
        flow.submitted(Action.ENABLE, 14);
        Assert.assertTrue(flow.receive("LimboAuth >> Password is wrong!", 15));
        Assert.assertEquals("wrong_password", flow.result());
        flow.submitted(Action.LOGOUT, 20);
        Assert.assertFalse(flow.receive("LimboAuth >> Successfully disabled 2FA!", 21));
        Assert.assertTrue(flow.receive("LimboAuth >> Please wait before next usage!", 22));
        Assert.assertEquals("wait_retry", flow.result());
    }

    @Test
    public void logoutNeedsAnExactReplyInItsOwnWindow() {
        String cleared = "LimboAuth >> Your session is now destroyed, you'll need to log in again after reconnecting.";
        LimboAuthSetup flow = new LimboAuthSetup();
        Assert.assertFalse(Action.LOGOUT.requiresInput());
        Assert.assertFalse(flow.receive(cleared, 0));
        flow.submitted(Action.DISABLE, 1);
        Assert.assertFalse(flow.receive(cleared, 2));
        flow.submitted(Action.LOGOUT, 3);
        Assert.assertFalse(flow.receive("<player> " + cleared, 4));
        Assert.assertTrue(flow.receive("LimboAuth >> Please wait before next usage!", 5));
        Assert.assertFalse(flow.receive(cleared, 6));
        Assert.assertEquals("wait_retry", flow.result());
        flow.submitted(Action.LOGOUT, 100);
        Assert.assertFalse(flow.receive(cleared, 10100));
        Assert.assertEquals("timeout", flow.result());
        flow.submitted(Action.LOGOUT, 10101);
        Assert.assertTrue(flow.receive(cleared, 10102));
        Assert.assertEquals("logged_out", flow.result());
        Assert.assertFalse(flow.receive(cleared, 10103));
    }
}
