package industries.angelic.wawelauth.client.gui;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.client.gui.PluginToolsPopup.Tool;
import industries.angelic.wawelauth.client.gui.PopupView.Style;

public class PluginToolsPopupTest extends FakeFormHost implements PluginToolsPopup.Surface {

    private static final String CLEARED = "LimboAuth >> Your session is now destroyed, you'll need to log in again after reconnecting.";
    private static final String ENABLED = "LimboAuth >> Successfully enabled 2FA!";
    private static final String KEY = "LimboAuth >> Your 2FA token (Click to copy): ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private boolean current = true, accepted = true;
    private long time;

    @Override
    public boolean current() {
        return current;
    }

    @Override
    public long now() {
        return time;
    }

    @Override
    public boolean send(String command) {
        events.add(command.split(" ")[0]);
        return accepted;
    }

    @Override
    public void disconnect() {
        events.add("disconnect");
    }

    @Override
    public boolean copy(String text) {
        if (clipboardAvailable) events.add("copied " + text.split("\n").length);
        return clipboardAvailable;
    }

    private PluginToolsPopup open(Tool tool) {
        PluginToolsPopup popup = new PluginToolsPopup(this, tool, "example.invalid", "Test", () -> events.add("back"));
        bind(popup);
        return popup;
    }

    private PluginToolsPopup enroll() {
        PluginToolsPopup popup = open(Tool.FACTOR);
        popup.controls.get(0).press.run();
        focused.set("example");
        popup.submit();
        Assert.assertTrue(popup.enrolling());
        Assert.assertTrue(popup.receive(ENABLED));
        Assert.assertTrue(popup.receive(KEY));
        return popup;
    }

    @Test
    public void authMeOnlyClosesOnCancelOrSuccessfulSend() {
        PluginToolsPopup popup = open(Tool.AUTHME_LOGOUT);
        Assert.assertEquals(2, popup.controls.size());
        popup.controls.get(0).press.run();
        Assert.assertEquals(Collections.singletonList("back"), events);
        popup = open(Tool.AUTHME_LOGOUT);
        accepted = false;
        popup.submit();
        Assert.assertFalse(popup.disposed);
        accepted = true;
        popup.controls.get(1).press.run();
        popup.submit();
        Assert.assertEquals(Arrays.asList("back", "/logout", "/logout", "back"), events);
    }

    @Test
    public void limboWaitsForConfirmationAndResetsDisconnectOnReopen() {
        PluginToolsPopup popup = open(Tool.LIMBO_LOGOUT);
        popup.controls.get(0).press.run();
        popup.close();
        popup = open(Tool.LIMBO_LOGOUT);
        Assert.assertEquals(Style.CHECKED, popup.controls.get(0).style);
        popup.controls.get(2).press.run();
        popup.close();
        popup.submit();
        Assert.assertFalse(popup.receive("LimboAuth >> Successfully disabled 2FA!"));
        Assert.assertEquals(Arrays.asList("back", "/destroysession"), events);
        Assert.assertTrue(popup.receive(CLEARED));
        popup.tick();
        popup.tick();
        Assert.assertEquals(Arrays.asList("back", "/destroysession", "disconnect"), events);
    }

    @Test
    public void stayConnectedSurvivesResizeAndCannotChangeWhileWaiting() {
        PluginToolsPopup popup = open(Tool.LIMBO_LOGOUT);
        Runnable toggle = popup.controls.get(0).press;
        toggle.run();
        bind(popup);
        Assert.assertEquals(Style.UNCHECKED, popup.controls.get(0).style);
        popup.submit();
        toggle.run();
        Assert.assertTrue(popup.receive(CLEARED));
        popup.tick();
        Assert.assertEquals(1, popup.controls.size());
        popup.controls.get(0).press.run();
        Assert.assertEquals(Arrays.asList("/destroysession", "back"), events);
    }

    @Test
    public void rejectedCodeRefocusesAndCancelReturnsToMenu() {
        PluginToolsPopup popup = open(Tool.FACTOR);
        popup.controls.get(1).press.run();
        focused.set("123");
        popup.submit();
        Assert.assertTrue(events.isEmpty());
        focused.set("007123");
        popup.submit();
        Assert.assertNull(focused);
        Assert.assertTrue(popup.receive("LimboAuth >> Wrong 2FA key!"));
        popup.tick();
        Assert.assertEquals("", focused.value());
        popup.close();
        Assert.assertEquals(3, popup.controls.size());
        Assert.assertTrue(popup.fields.isEmpty());
        popup.close();
        Assert.assertEquals(Arrays.asList("/2fa", "back"), events);
    }

    @Test
    public void setupRequiresAcknowledgementAndCopyIncludesEveryPage() {
        PluginToolsPopup popup = enroll();
        String codes = String.join(", ", Collections.nCopies(17, "aaaa-bbbb-cccc-dddd"));
        Assert.assertTrue(popup.receive("LimboAuth >> Your recovery codes (Click to copy): " + codes));
        popup.tick();
        popup.close();
        clipboardAvailable = false;
        popup.controls.get(0).press.run();
        Assert.assertTrue(popup.controls.get(0).label.endsWith("copy_failed"));
        for (int i = 0; i < 40; i++) popup.tick();
        Assert.assertTrue(popup.controls.get(0).label.endsWith("copy_key"));
        clipboardAvailable = true;
        popup.controls.get(0).press.run();
        popup.controls.get(1).press.run();
        popup.close();
        Assert.assertTrue(popup.controls.get(1).label.endsWith("next"));
        popup.init(320, 240, () -> focused = popup.takeFocus());
        Assert.assertTrue(popup.top >= PopupPalette.FORM_PADDING);
        Assert.assertTrue(popup.bottom <= 240 - PopupPalette.FORM_PADDING);
        popup.controls.get(1).press.run();
        Runnable copy = popup.controls.get(0).press;
        copy.run();
        popup.controls.get(1).press.run();
        copy.run();
        Assert.assertEquals(Arrays.asList("/2fa", "copied 1", "copied 17", "back"), events);
    }

    @Test
    public void keyWithoutCodesStillNeedsExplicitDone() {
        PluginToolsPopup popup = enroll();
        time = 10000;
        popup.tick();
        popup.close();
        Assert.assertFalse(popup.disposed);
        Assert.assertEquals("gui.done", popup.controls.get(1).label);
        popup.controls.get(1).press.run();
        Assert.assertTrue(popup.disposed);
    }

    @Test
    public void connectionChangeDisposesEvenWhileWaiting() {
        PluginToolsPopup popup = enroll();
        current = false;
        Assert.assertFalse(popup.receive(KEY));
        popup.tick();
        Assert.assertTrue(popup.disposed);
        Assert.assertEquals(Arrays.asList("/2fa", "back"), events);
    }
}
