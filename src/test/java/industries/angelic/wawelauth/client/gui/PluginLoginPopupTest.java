package industries.angelic.wawelauth.client.gui;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.client.auth.LoginPlugin;
import industries.angelic.wawelauth.client.auth.PluginPrompts;

public class PluginLoginPopupTest extends FakeFormHost implements PluginLoginPopup.Surface {

    private static final String REGISTER = "Please, register to the server with the command: /register <password> <ConfirmPassword>";
    private static final String LOGIN = "LimboAuth >> Please, login using /login <password>, you have 3 attempts.";
    private final PluginPrompts prompts = new PluginPrompts(0);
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
    public void reconnect(String password) {
        events.add("reconnect");
    }

    private PluginLoginPopup open(String message, boolean automatic) {
        prompts.receive(message, time);
        PluginLoginPopup popup = new PluginLoginPopup(
            this,
            "test",
            prompts,
            prompts.take(time),
            automatic,
            () -> events.add("back"));
        bind(popup);
        return popup;
    }

    @Test
    public void automaticPromptRequiresFocusAndTabChangesDiscardInput() {
        PluginLoginPopup popup = open(REGISTER, true);
        Assert.assertNull(focused);
        popup.tab(false);
        focused = popup.takeFocus();
        Assert.assertSame(popup.fields.get(0), focused);
        focused.set("example");
        popup.tab(false);
        focused = popup.takeFocus();
        Assert.assertSame(popup.fields.get(1), focused);
        focused.set("other");
        popup.submit();
        Assert.assertTrue(events.isEmpty());
        bind(popup);
        Assert.assertSame(popup.fields.get(1), focused);
        Assert.assertEquals("other", focused.value());
        popup.controls.get(0).press.run();
        Assert.assertEquals(1, popup.fields.size());
        Assert.assertEquals("", focused.value());
        focused.set("example");
        Assert.assertNull(popup.interrupt());
        popup.controls.get(1).press.run();
        Assert.assertEquals("", focused.value());
        Assert.assertEquals(
            "",
            popup.fields.get(1)
                .value());
    }

    @Test
    public void reconnectNeedsMatchingFieldsAndFreshConfirmation() {
        PluginLoginPopup popup = open(REGISTER, true);
        popup.fields.get(0)
            .set("example");
        Assert.assertNotNull(popup.interrupt());
        Assert.assertEquals(2, popup.controls.size());
        popup.submit();
        Assert.assertTrue(events.isEmpty());
        popup.fields.get(1)
            .set("example");
        popup.edited();
        popup.submit();
        Assert.assertEquals(Collections.singletonList("reconnect"), events);
        popup.dispose();
        Assert.assertEquals(
            "",
            popup.fields.get(0)
                .value());
        PluginPrompts fresh = new PluginPrompts(0);
        fresh.receive(REGISTER, 1);
        PluginLoginPopup retry = new PluginLoginPopup(this, "test", fresh, fresh.take(1), true, () -> {});
        retry.restoreRegistration("example");
        bind(retry);
        retry.tick();
        Assert.assertNull(focused);
        Assert.assertEquals(Collections.singletonList("reconnect"), events);
        retry.submit();
        retry.submit();
        Assert.assertEquals(Arrays.asList("reconnect", "/register"), events);
        Assert.assertNull(retry.interrupt());
        Assert.assertEquals(
            "",
            retry.fields.get(1)
                .value());
    }

    @Test
    public void replacementScreenPreservesOnlyAnUnfinishedRegistration() {
        PluginLoginPopup popup = open(REGISTER, true);
        Assert.assertNull(popup.interrupt());
        popup.fields.get(1)
            .set("partial");
        PluginLoginPopup.Draft draft = popup.interrupt();
        popup.dispose();
        PluginLoginPopup disconnected = new PluginLoginPopup(
            this,
            "test",
            LoginPlugin.AUTHME,
            draft,
            () -> events.add("reason"));
        bind(disconnected);
        Assert.assertEquals(
            "partial",
            disconnected.fields.get(1)
                .value());
        Assert.assertNull(disconnected.interrupt());
        disconnected.close();
        Assert.assertEquals(
            "",
            disconnected.fields.get(1)
                .value());
        Assert.assertEquals(Collections.singletonList("reason"), events);
    }

    @Test
    public void limboRejectsThenChallengesAndExpires() {
        PluginLoginPopup popup = open(LOGIN, false);
        Assert.assertEquals(2, popup.controls.size());
        focused.set("example");
        popup.submit();
        Assert.assertFalse(popup.editing());
        prompts.receive("LimboAuth >> You've entered the wrong password, you have 2 attempts left.", ++time);
        popup.tick();
        Assert.assertTrue(popup.editing());
        Assert.assertEquals("", focused.value());
        focused.set("example");
        popup.submit();
        prompts.receive("LimboAuth >> Please, enter your 2FA key using /2fa <key>", ++time);
        popup.tick();
        Assert.assertEquals("", focused.value());
        focused.set("123");
        popup.submit();
        Assert.assertTrue(popup.editing());
        focused.set("007123");
        popup.submit();
        time += 5000;
        popup.tick();
        Assert.assertEquals(Arrays.asList("/login", "/login", "/2fa", "back"), events);
    }

    @Test
    public void refusedSubmissionAndConnectionChangeClearTheForm() {
        PluginLoginPopup popup = open(LOGIN, false);
        accepted = false;
        focused.set("example");
        popup.submit();
        Assert.assertFalse(prompts.waiting(time));
        Assert.assertEquals("", focused.value());
        current = false;
        focused.set("example");
        popup.submit();
        popup.tick();
        Assert.assertEquals("", focused.value());
        Assert.assertEquals(Arrays.asList("/login", "back"), events);
    }
}
