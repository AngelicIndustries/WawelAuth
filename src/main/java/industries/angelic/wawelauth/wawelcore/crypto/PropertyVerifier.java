package industries.angelic.wawelauth.wawelcore.crypto;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.Signature;
import java.security.SignatureException;

import industries.angelic.wawelauth.wawelcore.util.Base64Decoding;

/** Verify a Yggdrasil property with the selected issuer's key even when the launcher customizes authlib. */
public final class PropertyVerifier {

    static final String ALGORITHM = "SHA1withRSA";

    private PropertyVerifier() {}

    public static boolean verify(String value, String signatureBase64, PublicKey key) {
        if (value == null || signatureBase64 == null || key == null) return false;
        try {
            byte[] sigBytes = Base64Decoding.decode(signatureBase64);
            Signature sig = Signature.getInstance(ALGORITHM);
            sig.initVerify(key);
            sig.update(value.getBytes(StandardCharsets.UTF_8));
            return sig.verify(sigBytes);
        } catch (NoSuchAlgorithmException | InvalidKeyException | SignatureException | IllegalArgumentException e) {
            return false;
        }
    }
}
