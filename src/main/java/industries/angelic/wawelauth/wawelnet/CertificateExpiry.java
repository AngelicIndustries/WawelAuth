package industries.angelic.wawelauth.wawelnet;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/** One warning schedule per installed chain. A short-lived intermediate can expire before the leaf. */
final class CertificateExpiry {

    private final Instant expires;
    private final String certificate;
    private Instant nextWarning;

    CertificateExpiry(Instant... chain) {
        int first = 0;
        for (int i = 1; i < chain.length; i++) {
            if (chain[i].isBefore(chain[first])) first = i;
        }
        expires = chain[first];
        certificate = first == 0 ? "HTTPS server certificate" : "HTTPS issuer certificate at chain index " + first;
        nextWarning = expires.minus(30, ChronoUnit.DAYS);
    }

    String warning(Instant now) {
        if (now.isBefore(nextWarning)) return null;
        boolean expired = !now.isBefore(expires);
        nextWarning = now.plus(1, ChronoUnit.DAYS);
        if (!expired && nextWarning.isAfter(expires)) nextWarning = expires;
        return certificate + (expired ? " expired at " : " expires at ") + expires + ". Renew the certificate chain.";
    }
}
