package industries.angelic.wawelauth.client.gui;

import java.nio.charset.StandardCharsets;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.wawelcore.image.GifUtil;

public class TextureUploadPreviewTest {

    @Test
    public void recognizesBothGifSignatures() {
        Assert.assertTrue(GifUtil.isGif("GIF87a".getBytes(StandardCharsets.US_ASCII)));
        Assert.assertTrue(GifUtil.isGif("GIF89a".getBytes(StandardCharsets.US_ASCII)));
    }

    @Test
    public void rejectsNonGifAndTruncatedHeaders() {
        Assert.assertFalse(GifUtil.isGif(null));
        Assert.assertFalse(GifUtil.isGif(new byte[0]));
        Assert.assertFalse(GifUtil.isGif("GIF89".getBytes(StandardCharsets.US_ASCII)));
        Assert.assertFalse(GifUtil.isGif("GIF88a".getBytes(StandardCharsets.US_ASCII)));
        Assert.assertFalse(GifUtil.isGif("\u0089PNG\r\n".getBytes(StandardCharsets.ISO_8859_1)));
    }
}
