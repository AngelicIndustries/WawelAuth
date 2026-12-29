package industries.angelic.wawelauth.wawelnet;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.bouncycastle.asn1.pkcs.PrivateKeyInfo;
import org.bouncycastle.asn1.x509.KeyPurposeId;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.openssl.PEMKeyPair;
import org.bouncycastle.openssl.PEMParser;

/** Server credentials only. The client still decides which issuers it trusts. */
final class HttpsCertificate {

    final PrivateKey privateKey;
    final X509Certificate[] chain;
    final byte[] pemDigest;

    HttpsCertificate(PrivateKey privateKey, X509Certificate... chain) {
        this(privateKey, chain, null);
    }

    private HttpsCertificate(PrivateKey privateKey, X509Certificate[] chain, byte[] pemDigest) {
        this.pemDigest = pemDigest;
        this.privateKey = privateKey;
        this.chain = chain;
    }

    /** Read and validate the same bytes, even when a renewal replaces symlinks between polls. */
    static HttpsCertificate readPem(Path directory, byte[] installedDigest)
        throws IOException, GeneralSecurityException {
        byte[] certificates = read(directory.resolve("fullchain.pem"));
        byte[] privateKey = read(directory.resolve("privkey.pem"));
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] chainHash = digest.digest(certificates);
            digest.update(chainHash);
            byte[] source = digest.digest(privateKey);
            if (Arrays.equals(source, installedDigest)) return null;
            return parse(certificates, privateKey, source);
        } finally {
            Arrays.fill(privateKey, (byte) 0);
        }
    }

    private static byte[] read(Path file) throws IOException {
        if (!Files.isRegularFile(file) || Files.size(file) > 1024 * 1024)
            throw new IOException("Expected a PEM file up to 1 MiB at " + file);
        return Files.readAllBytes(file);
    }

    private static HttpsCertificate parse(byte[] certificates, byte[] privateKey, byte[] source)
        throws IOException, GeneralSecurityException {
        List<X509Certificate> chain = new ArrayList<>();
        JcaX509CertificateConverter converter = new JcaX509CertificateConverter();
        try (PEMParser parser = open(certificates)) {
            Object entry;
            while ((entry = parser.readObject()) != null) {
                if (!(entry instanceof X509CertificateHolder)) throw new CertificateException("Expected X.509 chain");
                X509Certificate cert = converter.getCertificate((X509CertificateHolder) entry);
                cert.checkValidity();
                if (!chain.isEmpty()) {
                    X509Certificate previous = chain.get(chain.size() - 1);
                    if (cert.getBasicConstraints() < 0 || !previous.getIssuerX500Principal()
                        .equals(cert.getSubjectX500Principal()))
                        throw new CertificateException("Expected leaf first followed by its issuers");
                    previous.verify(cert.getPublicKey());
                }
                chain.add(cert);
            }
        }
        if (chain.isEmpty()) throw new CertificateException("Empty fullchain.pem");
        X509Certificate leaf = chain.get(0);
        boolean[] keyUsage = leaf.getKeyUsage();
        if (keyUsage != null && !keyUsage[0])
            throw new CertificateException("HTTPS requires digitalSignature key usage");
        List<String> usage = leaf.getExtendedKeyUsage();
        if (leaf.getBasicConstraints() >= 0 || (usage != null && !usage.contains(KeyPurposeId.id_kp_serverAuth.getId())
            && !usage.contains(KeyPurposeId.anyExtendedKeyUsage.getId())))
            throw new CertificateException("Expected a TLS server certificate");

        String algorithm = leaf.getPublicKey()
            .getAlgorithm();
        if (!"RSA".equals(algorithm) && !"EC".equals(algorithm))
            throw new CertificateException("Expected RSA or EC certificate");
        PrivateKey key;
        try (PEMParser parser = open(privateKey)) {
            Object entry = parser.readObject();
            if (entry instanceof PEMKeyPair) entry = ((PEMKeyPair) entry).getPrivateKeyInfo();
            if (!(entry instanceof PrivateKeyInfo) || parser.readObject() != null)
                throw new IOException("Expected one unencrypted key in privkey.pem");
            key = KeyFactory.getInstance(algorithm)
                .generatePrivate(new PKCS8EncodedKeySpec(((PrivateKeyInfo) entry).getEncoded()));
        }

        // Renewal can replace the chain and key at different times. Check the pair before publishing either.
        byte[] challenge = new byte[32];
        new SecureRandom().nextBytes(challenge);
        Signature proof = Signature.getInstance("RSA".equals(algorithm) ? "SHA256withRSA" : "SHA256withECDSA");
        proof.initSign(key);
        proof.update(challenge);
        byte[] signature = proof.sign();
        proof.initVerify(leaf.getPublicKey());
        proof.update(challenge);
        if (!proof.verify(signature)) throw new CertificateException("HTTPS key and certificate do not match");
        return new HttpsCertificate(key, chain.toArray(new X509Certificate[0]), source);
    }

    private static PEMParser open(byte[] data) {
        return new PEMParser(new InputStreamReader(new ByteArrayInputStream(data), StandardCharsets.US_ASCII));
    }
}
