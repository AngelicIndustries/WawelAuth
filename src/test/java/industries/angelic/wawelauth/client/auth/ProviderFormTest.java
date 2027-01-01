package industries.angelic.wawelauth.client.auth;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.auth.ProviderDiscovery.Review;

public class ProviderFormTest implements AccountForm.View, ProviderEditor.Service {

    private final Queue<Runnable> ui = new ArrayDeque<>();
    private final CompletableFuture<Review> pending = new CompletableFuture<>();
    private int writes;
    private final Review offer = new Review("Example", "https://example.test", "fingerprint", () -> writes++);
    private int requests;
    private String status;
    private Review shown;
    private String stored = "Example";

    private ProviderDiscovery discovery() {
        return new ProviderDiscovery((name, url) -> {
            requests++;
            Assert.assertEquals("Example", name);
            Assert.assertEquals("https://example.test", url);
            return pending;
        }, ui::add, this, review -> shown = review);
    }

    @Test
    public void onlyExplicitTrustSavesTheReviewedProviderOnce() {
        ProviderDiscovery flow = discovery();
        flow.submit(" ", "");
        Assert.assertEquals("wawelauth.gui.add_provider.error.name_required", status);
        flow.submit("Example", " ");
        Assert.assertEquals("wawelauth.gui.add_provider.error.url_required", status);
        Assert.assertEquals(0, requests);
        flow.submit(" Example ", " https://example.test ");
        flow.submit("different", "unrelated");
        Assert.assertEquals(1, requests);
        pending.complete(offer);
        Assert.assertNull(shown);
        ui.remove()
            .run();
        Assert.assertSame(offer, shown);
        Assert.assertEquals(0, writes);
        shown.trust();
        Assert.assertThrows(IllegalStateException.class, shown::trust);
        Assert.assertEquals(1, writes);
    }

    @Test
    public void closingWhileDiscoveryReplyIsQueuedDoesNotOpenReview() {
        ProviderDiscovery flow = discovery();
        flow.submit("Example", "https://example.test");
        pending.complete(offer);
        flow.close();
        ui.remove()
            .run();
        Assert.assertNull(shown);
        Assert.assertEquals(0, writes);
        Assert.assertThrows(IllegalStateException.class, offer::trust);
    }

    @Test
    public void rejectingOrFailingToSaveDisarmsTrust() {
        offer.reject();
        Assert.assertThrows(IllegalStateException.class, offer::trust);
        Assert.assertEquals(0, writes);
        Review conflict = new Review("Example", "root", null, () -> {
            writes++;
            throw new IllegalArgumentException("Already exists");
        });
        Assert.assertThrows(IllegalArgumentException.class, conflict::trust);
        Assert.assertThrows(IllegalStateException.class, conflict::trust);
        Assert.assertEquals(1, writes);
    }

    @Test
    public void failedDiscoveryAllowsRetry() {
        ProviderDiscovery flow = discovery();
        flow.submit("Example", "https://example.test");
        pending.completeExceptionally(new IllegalArgumentException("Missing metadata"));
        ui.remove()
            .run();
        Assert.assertTrue(flow.ready());
        Assert.assertEquals("Missing metadata", status);
        Assert.assertNull(shown);
    }

    @Test
    public void managedProvidersRejectRenameAndRemoval() {
        ProviderEditor editor = new ProviderEditor(stored, false, this);
        Assert.assertFalse(editor.dirty("Other"));
        Assert.assertNotNull(editor.apply("Other"));
        Assert.assertThrows(IllegalStateException.class, editor::remove);
        Assert.assertEquals("Example", stored);
    }

    @Test
    public void failureKeepsTheLastSavedNameForResetAndDeletion() {
        ProviderEditor editor = new ProviderEditor(stored, true, this);
        Assert.assertFalse(editor.dirty(" Example "));
        Assert.assertNotNull(editor.apply(" "));
        Assert.assertTrue(editor.dirty("Next"));
        Assert.assertNull(editor.apply(" Next "));
        Assert.assertEquals("Next", stored);
        Assert.assertThrows(IllegalArgumentException.class, () -> editor.apply("Taken"));
        Assert.assertEquals("Next", editor.name());
        editor.remove();
        Assert.assertNull(stored);
    }

    @Override
    public void check(String name) {
        Assert.assertEquals(stored, name);
    }

    @Override
    public void rename(String previous, String next) {
        Assert.assertEquals(stored, previous);
        if ("Taken".equals(next)) throw new IllegalArgumentException("Already exists");
        stored = next;
    }

    @Override
    public void remove(String name) {
        Assert.assertEquals(stored, name);
        stored = null;
    }

    @Override
    public void message(String key, Tone tone) {
        status = key;
    }

    @Override
    public void text(String text, Tone tone) {
        status = text;
    }

    @Override
    public void deviceCode(String code) {}
}
