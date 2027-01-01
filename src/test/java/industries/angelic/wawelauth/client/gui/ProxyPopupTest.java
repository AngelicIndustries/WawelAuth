package industries.angelic.wawelauth.client.gui;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.wawelclient.ProviderRegistry.ProbeOutcome;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxySettings;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxyType;

public class ProxyPopupTest extends FakeFormHost implements PopupView.Canvas {

    private final CompletableFuture<ProviderProxySettings> tested = new CompletableFuture<>();
    private final CompletableFuture<ProxyEditorTarget.Result> reply = new CompletableFuture<>();
    private ProviderProxySettings saved;
    private int status;

    private ProxyPopup open(boolean provider, String... subjects) {
        ProxyEditorTarget target = new ProxyEditorTarget(provider, new ProviderProxySettings(), "idle", subjects) {

            @Override
            Result probe(ProviderProxySettings settings) {
                tested.complete(settings);
                return reply.join();
            }

            @Override
            void save(ProviderProxySettings settings) {
                saved = settings;
            }
        };
        ProxyPopup popup = new ProxyPopup(this, target, null, () -> events.add("back"));
        bind(popup);
        return popup;
    }

    @Override
    public void text(String label, int x, int y, int width, int color, boolean centered) {
        if (label.endsWith("proxy_status_proxy")) status = color;
    }

    @Override
    public int accent() {
        return 0;
    }

    @Override
    public void fill(int left, int top, int right, int bottom, int color) {}

    @Test
    public void bothRoutesFitAndKeepTheDraftAcrossResize() {
        for (ProxyPopup popup : new ProxyPopup[] { open(true, "provider"), open(false, "server", "address") }) {
            Assert.assertEquals(4, popup.fields.size());
            Assert.assertEquals(6, popup.controls.size());
            Assert.assertEquals(41, popup.top);
            Assert.assertEquals(210, popup.controls.get(2).y);
            FormPopup.Field address = popup.fields.get(0), port = popup.fields.get(1);
            Assert.assertEquals(address.x + address.width + PopupPalette.FORM_GAP, port.x);
            address.set("localhost");
            popup.tick();
            Assert.assertNull(popup.controls.get(5).press);
            popup.init(320, 240, () -> focused = popup.takeFocus());
            Assert.assertSame(address, focused);
            Assert.assertEquals("localhost", address.value());
            Assert.assertEquals(popup.left + popup.inner, port.x + port.width);
            Assert.assertTrue(popup.top >= PopupPalette.FORM_PADDING);
            Assert.assertTrue(popup.bottom <= 240 - PopupPalette.FORM_PADDING);
        }
    }

    @Test
    public void enterAppliesThenClosesAndResetRestoresTheLastSave() {
        ProxyPopup popup = open(false, "server", "address");
        Runnable done = popup.controls.get(5).press;
        popup.fields.get(0)
            .set("[::1]:1080");
        done.run();
        Assert.assertTrue(events.isEmpty());
        popup.controls.get(0).press.run();
        popup.controls.get(1).press.run();
        popup.fields.get(2)
            .set("test");
        popup.fields.get(3)
            .set("fixture");
        popup.submit();
        Assert.assertTrue(saved.isEnabled());
        Assert.assertEquals(ProviderProxyType.SOCKS, saved.getType());
        Assert.assertEquals(
            "::1",
            popup.fields.get(0)
                .value());
        Assert.assertEquals(
            "1080",
            popup.fields.get(1)
                .value());
        Assert.assertTrue(events.isEmpty());
        popup.fields.get(1)
            .set("80");
        popup.tick();
        popup.controls.get(4).press.run();
        Assert.assertEquals(
            "1080",
            popup.fields.get(1)
                .value());
        Assert.assertNull(popup.controls.get(3).press);
        popup.submit();
        Assert.assertEquals(1, events.size());
        Assert.assertEquals(
            "",
            popup.fields.get(3)
                .value());
    }

    @Test
    public void editsObsoletePendingResultsAndNeverSaveTheTest() throws Exception {
        ProxyPopup popup = open(true, "provider");
        popup.fields.get(0)
            .set("localhost:1234");
        popup.tick();
        popup.controls.get(2).press.run();
        try {
            Assert.assertTrue(
                tested.get(5, TimeUnit.SECONDS)
                    .isEnabled());
            popup.fields.get(0)
                .set("localhost:5678");
            popup.tick();
            popup.submit();
            Assert.assertNull(saved);
            for (int i = 2; i <= 5; i++) Assert.assertNull(popup.controls.get(i).press);
        } finally {
            ProxyEditorTarget.Result result = new ProxyEditorTarget.Result();
            result.proxyOutcome = ProbeOutcome.SUCCESS;
            reply.complete(result);
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (popup.controls.get(2).press == null && System.nanoTime() < deadline) {
            Thread.sleep(1);
            popup.tick();
        }
        Assert.assertNotNull(popup.controls.get(3).press);
        popup.draw(this);
        Assert.assertEquals(PopupPalette.TEXT_SECONDARY, status);
        popup.close();
        Assert.assertNull(saved);
    }

    @Test
    public void invalidDraftStaysEditableAndClearOnReset() {
        ProxyPopup popup = open(true, "provider");
        popup.fields.get(1)
            .set("bad");
        popup.tick();
        popup.submit();
        popup.draw(this);
        Assert.assertEquals(PopupPalette.DANGER, status);
        Assert.assertNull(saved);
        popup.controls.get(4).press.run();
        popup.draw(this);
        Assert.assertEquals(PopupPalette.TEXT_SECONDARY, status);
        Assert.assertNull(popup.controls.get(4).press);
        Assert.assertNotNull(popup.controls.get(5).press);
    }

    @Test
    public void clippedSubjectsHaveFullTooltipsAndUnavailableTargetsOnlyOfferClose() {
        String subject = String.join("", java.util.Collections.nCopies(100, "long"));
        ProxyPopup popup = open(false, "server", subject);
        Assert.assertNull(popup.tooltip(popup.left, popup.top + 16));
        Assert.assertEquals(subject, popup.tooltip(popup.left, popup.top + 26));
        ProxyPopup unavailable = new ProxyPopup(this, null, "unavailable", () -> events.add("back"));
        bind(unavailable);
        Assert.assertTrue(unavailable.fields.isEmpty());
        Assert.assertEquals(1, unavailable.controls.size());
        unavailable.controls.get(0).press.run();
        Assert.assertEquals(1, events.size());
    }
}
