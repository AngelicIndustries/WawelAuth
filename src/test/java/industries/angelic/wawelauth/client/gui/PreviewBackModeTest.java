package industries.angelic.wawelauth.client.gui;

import org.junit.Assert;
import org.junit.Test;

public class PreviewBackModeTest {

    @Test
    public void elytraIsOnlyOfferedWhenSupported() {
        Assert.assertEquals(PreviewBackMode.CAPE, PreviewBackMode.NONE.next(false));
        Assert.assertEquals(PreviewBackMode.NONE, PreviewBackMode.CAPE.next(false));
        Assert.assertEquals(PreviewBackMode.CAPE, PreviewBackMode.NONE.next(true));
        Assert.assertEquals(PreviewBackMode.ELYTRA, PreviewBackMode.CAPE.next(true));
        Assert.assertEquals(PreviewBackMode.NONE, PreviewBackMode.ELYTRA.next(true));
    }

    @Test
    public void modeButtonFloatsOverThePlayerWithAFullSizeHoverTarget() {
        for (PreviewBackMode mode : PreviewBackMode.values()) {
            int[] calls = new int[2];
            PreviewButton.Surface surface = new PreviewButton.Surface() {

                @Override
                public void fill(int x, int y, int right, int bottom, int color) {
                    Assert.assertArrayEquals(new int[] { 10, 20, 32, 42 }, new int[] { x, y, right, bottom });
                    Assert.assertTrue((color >>> 24) > 0 && (color >>> 24) < 128);
                    calls[0]++;
                }

                @Override
                public void icon(String path, int x, int y, int width, int height, int tint) {
                    Assert.assertEquals(mode.icon(), path);
                    Assert.assertArrayEquals(
                        new int[] { 12, 22, 18, 18, 0xFFFFFFFF },
                        new int[] { x, y, width, height, tint });
                    calls[1]++;
                }
            };
            PreviewButton.draw(surface, mode.icon(), 10, 20, false);
            Assert.assertArrayEquals(new int[] { 0, 1 }, calls);
            PreviewButton.draw(surface, mode.icon(), 10, 20, true);
            Assert.assertArrayEquals(new int[] { 1, 2 }, calls);
        }
    }
}
