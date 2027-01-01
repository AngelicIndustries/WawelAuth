package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.client.gui.TextureEditor.*;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;

import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import industries.angelic.wawelauth.client.capecreator.CapeCreator;
import industries.angelic.wawelauth.client.capecreator.CapeExport;
import industries.angelic.wawelauth.client.render.animatedcape.CapeAnimation;
import industries.angelic.wawelauth.wawelclient.AccountStore;
import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.CapeUploadInfo;
import industries.angelic.wawelauth.wawelcore.data.TextureType;
import industries.angelic.wawelauth.wawelcore.image.ApngUtil;
import industries.angelic.wawelauth.wawelcore.image.GifUtil;

public class TextureEditorTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void dropAndStaleConfirmationLeaveAccountAlone() throws Exception {
        File home = temp.newFolder();
        File image = temp.newFile("texture.png");
        ImageIO.write(new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB), "png", image);
        try (AccountStore store = new AccountStore(home, home, ignored -> {})) {
            var provider = store.registry.getProvider(BuiltinProviders.OFFLINE_PROVIDER_NAME);
            var row = store.manager.authenticate(provider.getName(), "Preview", "")
                .get(10, TimeUnit.SECONDS);
            var draft = new TextureEditor(store.manager, provider, row, () -> false);
            Assert.assertTrue(draft.offer(image));
            draft.layout(320, 240);
            Assert.assertEquals(2, draft.buttons.size());
            for (Control c : draft.buttons) Assert.assertEquals(Style.ZONE, c.style);
            draft.submit();
            Assert.assertFalse(draft.busy());
            draft.selected(TextureType.SKIN, image);
            draft.layout(320, 240);
            Assert.assertTrue(draft.slim);
            for (Control c : draft.buttons) {
                Assert.assertTrue(c.y >= draft.top && c.y + c.height <= draft.bottom);
                Assert.assertTrue(c.x >= draft.left && c.x + c.width <= draft.left + draft.inner);
            }
            draft.submit();
            Assert.assertFalse(draft.busy());
            Assert.assertEquals(PopupPalette.DANGER, draft.statusColor);
            Assert.assertNull(
                store.manager.getAccount(row.getId())
                    .getLocalSkinPath());
            var gif = new TextureEditor(store.manager, provider, row, () -> true);
            Assert.assertTrue(gif.offer(temp.newFile("drop.GIF")));
            gif.layout(480, 270);
            Assert.assertFalse(gif.buttons.get(0).enabled);
            Assert.assertTrue(gif.buttons.get(1).enabled);
            gif.unavailable(new java.io.IOException("Invalid"));
            gif.layout(480, 270);
            Assert.assertEquals(1, gif.buttons.size());
            Assert.assertEquals(BACK, gif.buttons.get(0).id);
        }
    }

    @Test
    public void colorChannelsRememberHueAndRejectInvalidHex() {
        CapeColor color = new CapeColor();
        color.setRgb(0x00ff00);
        color.setRgb(0);
        color.slide(2, 120);
        Assert.assertEquals(0x00ff00, color.rgb);
        color.channels = true;
        color.slide(0, 120);
        Assert.assertEquals(0xffff00, color.rgb);
        Assert.assertEquals(Integer.valueOf(0x112233), CapeColor.parseHex("#123"));
        Assert.assertNull(CapeColor.parseHex("0xzz"));
    }

    @Test
    public void colorDraftSurvivesResizeAndCommitsOnlyOnValidSubmit() {
        int[] result = { -1, 0 };
        var picker = new CapeColorPopup(0x00ff00, rgb -> result[0] = rgb, () -> result[1]++, ignored -> {});
        picker.init(480, 270, () -> {});
        picker.edited("bad!");
        picker.init(320, 240, () -> {});
        Assert.assertEquals(PopupView.Style.DISABLED, picker.controls.get(3).style);
        picker.submit();
        Assert.assertArrayEquals(new int[] { -1, 0 }, result);
        picker.edited("#37F");
        Assert.assertEquals("#3377FF", picker.formatted());
        Assert.assertEquals(PopupView.Style.PRIMARY, picker.controls.get(3).style);
        picker.controls.get(3).press.run();
        Assert.assertArrayEquals(new int[] { 0x3377ff, 1 }, result);
    }

    @Test
    public void colorDragClampsToOneChannelAndStopsOnReleaseOrResize() {
        String[] text = { null };
        var picker = new CapeColorPopup(0x00ff00, rgb -> Assert.fail(), () -> {}, value -> text[0] = value);
        picker.init(CapeColor.WIDTH, CapeColor.HEIGHT, () -> {});
        picker.controls.get(1).press.run(); // RGB
        picker.edited("#");
        Assert.assertFalse(picker.scrollbar(Scrollbar.Event.PRESS, 40, 60)); // gap between tracks
        Assert.assertTrue(picker.scrollbar(Scrollbar.Event.PRESS, 23, 47));
        Assert.assertEquals(PopupView.Style.PRIMARY, picker.controls.get(3).style);
        Assert.assertTrue(picker.scrollbar(Scrollbar.Event.DRAG, 230, 85));
        Assert.assertEquals("#FFFF00", text[0]);
        Assert.assertTrue(picker.scrollbar(Scrollbar.Event.RELEASE, 230, 85));
        Assert.assertFalse(picker.scrollbar(Scrollbar.Event.DRAG, 0, 0));
        Assert.assertTrue(picker.scrollbar(Scrollbar.Event.PRESS, 23, 63));
        Assert.assertEquals("#FF0000", text[0]);
        picker.init(480, 270, () -> {});
        Assert.assertFalse(picker.scrollbar(Scrollbar.Event.DRAG, 240, 135));
        picker.controls.get(2).press.run(); // Cancel
    }

    @Test
    public void creatorKeepsControlsInsidePanelAsUploadAvailabilityChanges() throws Exception {
        var surface = new PreviewPopup.Surface() {

            public void small(String s, int x, int y, int w, int color) {}

            public void icon(String s, int x, int y, int w, int h, int tint) {}

            public void player(int x, int y, int w, int h, int mx, int my) {}

            public PreviewBackMode mode() {
                return PreviewBackMode.CAPE;
            }

            public void cycle() {}

            public void text(String s, int x, int y, int w, int color, boolean centered) {}

            public int accent() {
                return 0;
            }

            public void fill(int x, int y, int right, int bottom, int color) {}
        };
        var editor = new CapeEditor(
            null,
            temp.newFolder(),
            null,
            Runnable::run,
            () -> true,
            () -> false,
            f -> {},
            () -> {});
        var popup = new CapeCreatorPopup(editor, surface, () -> {}, () -> {});
        editor.closed = true; // Skip asynchronous preview generation for layout checks.
        for (int w : new int[] { 320, 480 }) {
            popup.init(w, 240, () -> {});
            for (CapeUploadInfo upload : new CapeUploadInfo[] { null, CapeUploadInfo.offline() }) {
                editor.uploadInfo = upload;
                popup.tick();
                popup.draw(surface);
                var footer = popup.controls.stream()
                    .filter(c -> c.y == popup.top + 158)
                    .toList();
                Assert.assertEquals(upload == null ? 2 : 3, footer.size());
                for (var c : popup.controls) {
                    Assert.assertTrue(c.x >= popup.left && c.x + c.width <= popup.left + popup.inner);
                    Assert.assertTrue(c.y >= popup.top && c.y + c.height <= popup.top + 185);
                }
                for (var a : footer) for (var b : footer) if (a != b) Assert.assertFalse(a.contains(b.x, b.y));
            }
        }
        popup.controls.stream()
            .filter(c -> c.label.equals("GIF"))
            .findFirst()
            .orElseThrow().press.run();
        Assert.assertEquals(CapeExport.Format.GIF, editor.saveFormat);
    }

    @Test
    public void bothCapeFormatsRoundTripThroughSharedDecoder() throws Exception {
        File png = temp.newFile("art.png");
        BufferedImage first = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        BufferedImage second = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 32; y++) for (int x = 0; x < 64; x++) {
            first.setRGB(x, y, 0xff00ff00);
            second.setRGB(x, y, 0xff0000ff);
        }
        java.nio.file.Files
            .write(png.toPath(), ApngUtil.write(new BufferedImage[] { first, second }, new int[] { 100, 100 }, 0));
        CapeCreator creator = new CapeCreator();
        creator.setImage(CapeCreator.loadImage(png), png.getName());
        for (CapeExport.Format format : CapeExport.Format.values()) {
            var result = creator.snapshot()
                .export((done, total) -> {}, format);
            var decoded = CapeAnimation.decodeAnimated(result.getData());
            Assert.assertNotNull(decoded);
            Assert.assertEquals(2, decoded.frameCount);
            Assert.assertEquals(format == CapeExport.Format.GIF, GifUtil.isGif(result.getData()));
        }
    }
}
