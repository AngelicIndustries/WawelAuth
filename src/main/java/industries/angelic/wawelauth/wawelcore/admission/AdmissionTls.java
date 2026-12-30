package industries.angelic.wawelauth.wawelcore.admission;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/** Dedicated admission CA. Never install keys or trust roots into the JVM default context. */
final class AdmissionTls {

    final SSLContext context;
    final int port;
    private final X509Certificate ca;
    private final X509Certificate local;

    AdmissionTls(Path directory, boolean proxy) throws IOException, GeneralSecurityException {
        List<String> lines = Files.readAllLines(directory.resolve("port"));
        if (lines.size() != 1 || !lines.get(0)
            .matches("[0-9]{1,5}")) throw new IOException("Invalid admission port");
        port = Integer.parseInt(lines.get(0));
        if (port < 1 || port > 65535) throw new IOException("Invalid admission port");
        ca = certificate(directory.resolve("admission-ca.der"));
        ca.checkValidity();
        if (ca.getBasicConstraints() < 0) throw new GeneralSecurityException("Expected an admission CA");
        local = leaf(directory.resolve("admission.der"), proxy);
        local.checkValidity();
        KeyStore roots = KeyStore.getInstance("JKS");
        roots.load(null, null);
        roots.setCertificateEntry("ca", ca);
        TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(roots);

        KeyStore keys = KeyStore.getInstance("JKS");
        keys.load(null, null);
        byte[] encoded = Files.readAllBytes(directory.resolve("admission-key.der"));
        try {
            RSAPrivateCrtKey key = (RSAPrivateCrtKey) KeyFactory.getInstance("RSA")
                .generatePrivate(new PKCS8EncodedKeySpec(encoded));
            if (!(local.getPublicKey() instanceof RSAPublicKey))
                throw new GeneralSecurityException("Expected RSA certificate");
            RSAPublicKey pub = (RSAPublicKey) local.getPublicKey();
            if (!key.getModulus()
                .equals(pub.getModulus())
                || !key.getPublicExponent()
                    .equals(pub.getPublicExponent()))
                throw new GeneralSecurityException("Admission key does not match certificate");
            keys.setKeyEntry("admission", key, new char[0], new X509Certificate[] { local, ca });
        } finally {
            Arrays.fill(encoded, (byte) 0);
        }
        KeyManagerFactory km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        km.init(keys, new char[0]);
        context = SSLContext.getInstance("TLS");
        context.init(km.getKeyManagers(), trust.getTrustManagers(), null);
    }

    private static X509Certificate certificate(Path file) throws GeneralSecurityException, IOException {
        try (InputStream stream = Files.newInputStream(file)) {
            return (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(stream);
        }
    }

    X509Certificate leaf(Path file, boolean proxy) throws GeneralSecurityException, IOException {
        X509Certificate cert = certificate(file);
        // An expired peer must not prevent other backends from starting. Check validity at every handshake.
        cert.verify(ca.getPublicKey());
        String purpose = proxy ? "1.3.6.1.5.5.7.3.1" : "1.3.6.1.5.5.7.3.2";
        if (cert.getBasicConstraints() >= 0 || !ca.getSubjectX500Principal()
            .equals(cert.getIssuerX500Principal())
            || !Collections.singletonList(purpose)
                .equals(cert.getExtendedKeyUsage()))
            throw new GeneralSecurityException("Wrong admission certificate role or issuer");
        return cert;
    }

    void checkValidity(X509Certificate remote) throws GeneralSecurityException {
        ca.checkValidity();
        local.checkValidity();
        remote.checkValidity();
    }

    static String[] protocols(String[] defaults) {
        return Arrays.stream(defaults)
            .filter(p -> p.equals("TLSv1.2") || p.equals("TLSv1.3"))
            .toArray(String[]::new);
    }
}
