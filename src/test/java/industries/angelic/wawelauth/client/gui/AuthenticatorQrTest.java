package industries.angelic.wawelauth.client.gui;

import org.junit.Assert;
import org.junit.Test;

import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.decoder.Decoder;

public class AuthenticatorQrTest {

    @Test
    public void enrollmentQrRoundTripsTheIssuerAccountAndManualKey() throws Exception {
        String key = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
        BitMatrix image = AuthenticatorQr.create("https://server.example:25565/game/auth", "First Last", key);
        Assert.assertTrue(image.getWidth() <= 96);
        // Remove the white quiet zone that surrounds the image on screen.
        int[] bounds = image.getEnclosingRectangle();
        BitMatrix modules = new BitMatrix(bounds[2], bounds[3]);
        for (int y = 0; y < bounds[3]; y++) for (int x = 0; x < bounds[2]; x++) {
            if (image.get(bounds[0] + x, bounds[1] + y)) modules.set(x, y);
        }
        String label = "server.example%20-%2025565%2Fgame%2Fauth";
        Assert.assertEquals(
            "otpauth://totp/" + label + ":First%20Last?secret=" + key + "&issuer=" + label,
            new Decoder().decode(modules)
                .getText());
    }
}
