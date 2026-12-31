package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.client.gui.StandalonePickerLayout.PAD;
import static industries.angelic.wawelauth.client.gui.StandalonePickerLayout.ROW;

import org.junit.Assert;
import org.junit.Test;

public class StandalonePickerLayoutTest {

    private static final int BUTTON = 18;

    @Test
    public void allJoinActionsAndAtLeastOneAccountFitAtMinimumVanillaResolution() {
        for (int controls = 1; controls <= 6; controls++) {
            for (int size : new int[] { 0, 1, 8, 100 }) {
                StandalonePickerLayout layout = new StandalonePickerLayout(
                    320,
                    240,
                    size,
                    true,
                    true,
                    controls,
                    BUTTON);
                Assert.assertTrue(layout.header >= PAD);
                Assert.assertTrue(layout.rows >= 1);
                Assert.assertTrue(layout.rows <= Math.max(1, size));
                Assert.assertEquals(layout.rows * ROW, layout.area);
                Assert.assertTrue(layout.stride > BUTTON);
                Assert.assertTrue(layout.actions >= layout.top + layout.area + 14);
                int bottom = layout.actions + (controls - 1) * layout.stride + BUTTON + PAD;
                Assert.assertEquals(layout.header - PAD + layout.panelHeight, bottom);
                Assert.assertTrue(bottom <= 240);
            }
        }
    }

    @Test
    public void serverAndWorldMatchTheClassicPickerAtDoubleGuiScale() {
        StandalonePickerLayout server = new StandalonePickerLayout(480, 270, 3, true, false, 3, BUTTON);
        Assert.assertEquals(146, server.left);
        Assert.assertEquals(188, server.width);
        Assert.assertEquals(66, server.header);
        Assert.assertEquals(92, server.top);
        Assert.assertEquals(144, server.actions);
        Assert.assertEquals(21, server.stride);
        Assert.assertEquals(150, server.panelHeight);

        StandalonePickerLayout world = new StandalonePickerLayout(480, 270, 4, false, false, 2, BUTTON);
        Assert.assertEquals(73, world.header);
        Assert.assertEquals(89, world.top);
        Assert.assertEquals(157, world.actions);
        Assert.assertEquals(135, world.panelHeight);
    }

    @Test
    public void shortListsUseTheirFullWidthAndLongListsReserveAnInertScrollGutter() {
        StandalonePickerLayout shortList = new StandalonePickerLayout(640, 480, 2, false, false, 1, BUTTON);
        Assert.assertEquals(2, shortList.rows);
        Assert.assertEquals(shortList.width, shortList.listWidth);
        StandalonePickerLayout longList = new StandalonePickerLayout(640, 480, 100, false, false, 1, BUTTON);
        Assert.assertEquals(8, longList.rows);
        Assert.assertEquals(longList.width - 7, longList.listWidth);
        int x = longList.left;
        int y = longList.top;
        Assert.assertTrue(longList.contains(x, y));
        Assert.assertTrue(longList.contains(x + longList.listWidth - 1, y + longList.area - 1));
        Assert.assertFalse(longList.contains(x - 1, y));
        Assert.assertFalse(longList.contains(x, y - 1));
        Assert.assertFalse(longList.contains(x + longList.listWidth, y));
        Assert.assertFalse(longList.contains(x, y + longList.area));
    }
}
