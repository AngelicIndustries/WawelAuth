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
}
