package industries.angelic.wawelauth.client.gui;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;

public class RemoveAccountPopupTest extends FakeFormHost {

    private final Queue<Runnable> ui = new ArrayDeque<>();
    private final CompletableFuture<Void> operation = new CompletableFuture<>();
    private ClientAccount live = row();
    private String detail;

    private static ClientAccount row() {
        ClientAccount account = new ClientAccount();
        account.setProviderName("First");
        account.setId(7);
        account.setProfileName("Preview");
        return account;
    }

    @Override
    public List<String> wrap(String text, int width) {
        if (text.contains("remove_from_store")) detail = text;
        return super.wrap(text, width);
    }

    private RemoveAccountPopup open() {
        RemoveAccountPopup popup = new RemoveAccountPopup(this, live, ui::add, id -> live, id -> {
            events.add("remove " + id);
            return operation;
        }, () -> events.add("back"), () -> events.add("removed"));
        bind(popup);
        return popup;
    }

    @Test
    public void warnsOnlyIfRemovalWillAttemptToEndTheSession() {
        open();
        Assert.assertFalse(detail.contains("remove_warning"));
        live.setClientToken("fixture");
        open();
        Assert.assertTrue(detail.contains("remove_warning"));
        live.setProviderName(BuiltinProviders.OFFLINE_PROVIDER_NAME);
        open();
        Assert.assertFalse(detail.contains("remove_warning"));
    }

    @Test
    public void enterAndCanceledClicksNeverRemove() {
        RemoveAccountPopup popup = open();
        Runnable confirm = popup.controls.get(1).press;
        popup.submit();
        popup.controls.get(0).press.run();
        confirm.run();
        Assert.assertEquals(Collections.singletonList("back"), events);
    }

    @Test
    public void changingProviderOrSessionOwnershipRequiresANewConfirmation() {
        RemoveAccountPopup popup = open();
        live = row();
        live.setProviderName("Second");
        popup.controls.get(1).press.run();
        Assert.assertNull(popup.controls.get(1).press);
        popup = open();
        live.setClientToken("fixture");
        popup.controls.get(1).press.run();
        Assert.assertNull(popup.controls.get(1).press);
        popup = open();
        live = null;
        popup.controls.get(1).press.run();
        Assert.assertNull(popup.controls.get(1).press);
        Assert.assertTrue(events.isEmpty());
    }

    @Test
    public void pendingRemovalSurvivesResizeAndCompletesOnceOnTheUiThread() {
        RemoveAccountPopup popup = open();
        Runnable confirm = popup.controls.get(1).press;
        confirm.run();
        popup.init(320, 240, () -> {});
        Assert.assertNull(popup.controls.get(0).press);
        Assert.assertNull(popup.controls.get(1).press);
        popup.close();
        confirm.run();
        operation.complete(null);
        Assert.assertEquals(Collections.singletonList("remove 7"), events);
        ui.remove()
            .run();
        confirm.run();
        Assert.assertEquals(Arrays.asList("remove 7", "removed"), events);
    }

    @Test
    public void failureAllowsLeavingButCannotRepeatTheOperation() {
        RemoveAccountPopup popup = open();
        Runnable confirm = popup.controls.get(1).press;
        confirm.run();
        operation.completeExceptionally(new IllegalStateException());
        ui.remove()
            .run();
        confirm.run();
        Assert.assertNull(popup.controls.get(1).press);
        popup.close();
        Assert.assertEquals(Arrays.asList("remove 7", "back"), events);
    }

    @Test
    public void lateCompletionCannotReopenTheManager() {
        RemoveAccountPopup popup = open();
        popup.controls.get(1).press.run();
        operation.complete(null);
        popup.dispose();
        ui.remove()
            .run();
        Assert.assertEquals(Collections.singletonList("remove 7"), events);
    }
}
