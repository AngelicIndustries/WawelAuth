package industries.angelic.wawelauth.client.gui;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;

import net.minecraft.client.gui.Gui;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

/** The otpauth label reserves ':' for the account separator. Preserve the port and path in both issuer fields. */
final class AuthenticatorQr {

    private AuthenticatorQr() {}

    private static String encode(String value) throws UnsupportedEncodingException {
        return URLEncoder.encode(value, "UTF-8")
            .replace("+", "%20");
    }

    static BitMatrix create(String root, String user, String key) throws UnsupportedEncodingException, WriterException {
        return forServer(root.substring("https://".length()), user, key);
    }

    static BitMatrix forServer(String address, String user, String key)
        throws UnsupportedEncodingException, WriterException {
        String issuer = encode(address.replace(":", " - "));
        String uri = "otpauth://totp/" + issuer + ":" + encode(user) + "?secret=" + key + "&issuer=" + issuer;
        return new QRCodeWriter().encode(uri, BarcodeFormat.QR_CODE, 1, 1);
    }

    static void drawQr(BitMatrix qr, int centerX, int centerY, int size) {
        if (qr == null || qr.getWidth() > size) return;
        int n = qr.getWidth(), scale = size / n;
        int x0 = centerX - n * scale / 2, y0 = centerY - n * scale / 2;
        Gui.drawRect(x0, y0, x0 + n * scale, y0 + n * scale, 0xffffffff);
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
            if (!qr.get(x, y)) continue;
            int start = x;
            while (x + 1 < n && qr.get(x + 1, y)) x++;
            Gui.drawRect(x0 + start * scale, y0 + y * scale, x0 + (x + 1) * scale, y0 + (y + 1) * scale, 0xff000000);
        }
    }

}
