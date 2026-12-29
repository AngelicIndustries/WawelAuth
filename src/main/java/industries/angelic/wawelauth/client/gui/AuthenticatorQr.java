package industries.angelic.wawelauth.client.gui;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;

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
        String issuer = encode(
            root.substring("https://".length())
                .replace(":", " - "));
        String uri = "otpauth://totp/" + issuer + ":" + encode(user) + "?secret=" + key + "&issuer=" + issuer;
        return new QRCodeWriter().encode(uri, BarcodeFormat.QR_CODE, 1, 1);
    }
}
