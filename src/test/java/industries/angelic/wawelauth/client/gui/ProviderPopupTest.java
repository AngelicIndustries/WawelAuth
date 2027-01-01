package industries.angelic.wawelauth.client.gui;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.client.auth.ProviderDiscovery.Review;
import industries.angelic.wawelauth.client.auth.ProviderEditor;

public class ProviderPopupTest extends FakeFormHost implements ProviderEditor.Service, PopupView.Canvas {

    private String saved = "Example";
    private boolean current = true;
    private int writes;

    @Override
    public void check(String name) {
        if (!current) throw new IllegalStateException("Provider changed");
        Assert.assertEquals(saved, name);
    }

    @Override
    public void rename(String previous, String next) {
        check(previous);
        saved = next;
    }

    @Override
    public void remove(String name) {
        check(name);
        saved = null;
    }

    @Override
    public List<String> wrap(String text, int width) {
        if (text.endsWith("api_root")) return Arrays.asList("A", "B", "C", "D", "E", "F", "G", "H");
        return Collections.singletonList(text);
    }

    @Override
    public void scaled(String text, int x, float y, float scale, int color) {
        events.add(text);
    }

    @Override
    public void text(String text, int x, int y, int width, int color, boolean centered) {}

    @Override
    public int accent() {
        return 0;
    }

    @Override
    public void fill(int left, int top, int right, int bottom, int color) {}

    private AddProviderPopup review(Runnable store) {
        Review offer = new Review("Example", "https://example.test", "fingerprint", store);
        AddProviderPopup popup = new AddProviderPopup(
            this,
            (name, url) -> CompletableFuture.completedFuture(offer),
            Runnable::run,
            events::add);
        bind(popup);
        popup.fields.get(0)
            .set("Example");
        popup.fields.get(1)
            .set(offer.root);
        popup.submit();
        Assert.assertTrue(popup.fields.isEmpty());
        return popup;
    }

    @Test
    public void longRootScrollsIndependentlyOfFingerprintAndTrust() {
        AddProviderPopup popup = review(() -> writes++);
        popup.submit();
        Assert.assertEquals(0, writes);
        popup.draw(this);
        Assert.assertEquals(Arrays.asList("A", "B", "C", "D", "E", "fingerprint"), events);
        Assert.assertTrue(popup.scroll(1));
        int x = popup.left + popup.inner - 2;
        Assert.assertTrue(popup.scrollbar(Scrollbar.Event.PRESS, x, popup.bodyY + 20));
        Assert.assertTrue(popup.scrollbar(Scrollbar.Event.DRAG, x, popup.bottom));
        Assert.assertTrue(popup.scrollbar(Scrollbar.Event.RELEASE, x, popup.bottom));
        events.clear();
        bind(popup);
        popup.draw(this);
        Assert.assertEquals(Arrays.asList("D", "E", "F", "G", "H", "fingerprint"), events);
        Runnable trust = popup.controls.get(1).press;
        trust.run();
        trust.run();
        Assert.assertEquals(1, writes);
    }

    @Test
    public void rejectionAndFailedSaveBothEndTrust() {
        AddProviderPopup popup = review(() -> writes++);
        Runnable trust = popup.controls.get(1).press;
        popup.close();
        trust.run();
        Assert.assertEquals(0, writes);
        popup = review(() -> {
            writes++;
            throw new IllegalStateException("Changed");
        });
        popup.controls.get(1).press.run();
        bind(popup);
        Assert.assertNull(popup.controls.get(1).press);
        Assert.assertEquals(1, writes);
    }

    private ProviderSettingsPopup settings(boolean editable) {
        ProviderSettingsPopup popup = new ProviderSettingsPopup(
            this,
            new ProviderEditor(saved, editable, this),
            "https://example.test",
            (name, proxy) -> events.add(name + "/" + proxy));
        bind(popup);
        return popup;
    }

    @Test
    public void unsavedRenameBlocksOtherActionsAndResetRestoresSavedName() {
        ProviderSettingsPopup popup = settings(true);
        Runnable oldProxy = popup.controls.get(0).press;
        focused.set("Draft");
        popup.tick();
        for (int i : new int[] { 0, 1, 4 }) Assert.assertNull(popup.controls.get(i).press);
        oldProxy.run();
        Assert.assertTrue(events.isEmpty());
        popup.controls.get(3).press.run();
        Assert.assertEquals(saved, focused.value());
        focused.set("Renamed");
        popup.submit();
        Assert.assertEquals("Renamed", saved);
        popup.controls.get(0).press.run();
        Assert.assertEquals(Collections.singletonList("Renamed/true"), events);
    }

    @Test
    public void confirmationCannotDeleteAfterCancellationOrReplacement() {
        ProviderSettingsPopup popup = settings(true);
        popup.controls.get(1).press.run();
        Assert.assertFalse(popup.editing());
        Runnable old = popup.controls.get(1).press;
        popup.close();
        popup.controls.get(1).press.run();
        old.run();
        Assert.assertEquals("Example", saved);
        current = false;
        popup.controls.get(1).press.run();
        Assert.assertFalse(popup.confirming());
        Assert.assertEquals("Example", saved);
        Assert.assertTrue(events.isEmpty());
    }

    @Test
    public void managedProviderHasNoEditorAndRechecksBeforeProxy() {
        ProviderSettingsPopup popup = settings(false);
        Assert.assertTrue(popup.fields.isEmpty());
        Assert.assertEquals(2, popup.controls.size());
        current = false;
        popup.controls.get(0).press.run();
        Assert.assertTrue(events.isEmpty());
        popup.close();
        Assert.assertEquals(Collections.singletonList("Example/false"), events);
    }
}
