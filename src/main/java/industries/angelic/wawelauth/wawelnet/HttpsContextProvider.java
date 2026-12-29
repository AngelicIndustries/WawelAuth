package industries.angelic.wawelauth.wawelnet;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.URI;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.cert.CertificateFactory;
import java.security.cert.CertificateParsingException;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.ExtendedKeyUsage;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.KeyPurposeId;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import cpw.mods.fml.common.StartupQuery;
import industries.angelic.wawelauth.Config;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.wawelcore.config.ServerConfig;
import industries.angelic.wawelauth.wawelcore.util.HexUtil;
import industries.angelic.wawelauth.wawelcore.util.OwnerOnlyFileIO;

/**
 * Provides the SSL context used by same-port HTTPS.
 * <p>
 * Netty 4.0.10 only ships {@link io.netty.handler.ssl.SslHandler}, not the
 * newer {@code SslContext} or {@code SelfSignedCertificate} helpers, so
 * certificate creation is delegated to Bouncy Castle and then fed into the JDK
 * TLS stack.
 */
public final class HttpsContextProvider {

    private static final String PRIVATE_KEY_FILE = "https-private.der";
    private static final String CERTIFICATE_FILE = "https-cert.der";
    private static final char[] KEY_PASSWORD = "wawelauth-local-https".toCharArray();
    private static final long CERT_VALIDITY_MS = 10L * 365L * 24L * 60L * 60L * 1000L;

    // Handshakes keep using the published context while the monitor reads and validates a candidate.
    private static volatile Active active;
    private static ScheduledExecutorService monitor;
    private static Instant nextFailureLog = Instant.MIN;

    private HttpsContextProvider() {}

    public static synchronized void prepareForStartup() {
        if (active != null) return;
        try {
            if (Config.server()
                .getHttp()
                .usesExternalCertificate()) {
                install(loadExternal(null));
            } else {
                install(loadOrGenerate(new File(Config.getConfigDir(), "data")));
            }
        } catch (StartupQuery.AbortedException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Failed to initialize same-port HTTPS", e);
        }
    }

    private static Active current() {
        Active context = active;
        if (context == null) throw new IllegalStateException("Same-port HTTPS is not active");
        return context;
    }

    public static SSLEngine newServerEngine() {
        SSLEngine engine = current().context.createSSLEngine();
        engine.setUseClientMode(false);
        engine.setEnabledProtocols(filterSupportedProtocols(engine.getSupportedProtocols()));
        return engine;
    }

    public static String getCertificateFingerprint() {
        return current().fingerprint;
    }

    public static synchronized void startMonitoring() {
        if (active == null || monitor != null) return;
        ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "WawelAuth-HTTPS");
            thread.setDaemon(true);
            return thread;
        });
        monitor = worker;
        int seconds = active.pemDigest == null ? 3600 : 10;
        worker.scheduleWithFixedDelay(() -> {
            synchronized (HttpsContextProvider.class) {
                if (monitor == worker) checkCertificate(Instant.now());
            }
        }, seconds, seconds, TimeUnit.SECONDS);
    }

    public static synchronized void shutdown() {
        if (monitor != null) monitor.shutdownNow();
        monitor = null;
        active = null;
        nextFailureLog = Instant.MIN;
    }

    static synchronized void checkCertificate(Instant now) {
        if (active == null) return;
        if (active.pemDigest != null) {
            try {
                HttpsCertificate changed = loadExternal(active.pemDigest);
                if (changed != null) install(changed);
                nextFailureLog = Instant.MIN;
            } catch (Exception e) {
                if (!now.isBefore(nextFailureLog)) {
                    WawelAuth.LOG.warn(
                        "HTTPS reload failed ({}). Keeping the active certificate and retrying. Check fullchain.pem and privkey.pem.",
                        e.getClass()
                            .getSimpleName());
                    nextFailureLog = now.plus(1, ChronoUnit.HOURS);
                }
            }
        }
        active.warnIfExpiring(now);
    }

    /** An explicit reload revalidates the files even when their contents have not changed. */
    public static synchronized String reloadExternal() throws Exception {
        if (active == null || active.pemDigest == null) throw new IllegalStateException("External HTTPS is not active");
        HttpsCertificate loaded = loadExternal(null);
        if (!Arrays.equals(active.pemDigest, loaded.pemDigest)) install(loaded);
        nextFailureLog = Instant.MIN;
        return active.fingerprint;
    }

    private static HttpsCertificate loadExternal(byte[] installedDigest) throws Exception {
        URI origin = new URI(
            Config.server()
                .getPublicBaseUrl());
        if (!"https".equalsIgnoreCase(origin.getScheme()) || origin.getHost() == null)
            throw new IOException("External HTTPS requires an HTTPS publicBaseUrl");
        HttpsCertificate loaded = HttpsCertificate
            .readPem(new File(Config.getConfigDir(), "https").toPath(), installedDigest);
        if (loaded == null) return null;
        if (!containsSubjectAltName(loaded.chain[0].getSubjectAlternativeNames(), subjectAltName(origin.getHost())))
            throw new IOException("External HTTPS certificate does not cover " + origin.getHost());
        return loaded;
    }

    private static void install(HttpsCertificate loaded) throws Exception {
        Active candidate = new Active(loaded);
        active = candidate;
        nextFailureLog = Instant.MIN;
        WawelAuth.LOG.info(
            "Same-port HTTPS enabled with {} certificate fingerprint SHA-256 {}",
            loaded.pemDigest != null ? "external" : "self-signed",
            candidate.fingerprint);
        candidate.warnIfExpiring(Instant.now());
    }

    private static final class Active {

        final SSLContext context;
        final String fingerprint;
        final byte[] pemDigest;
        final CertificateExpiry expiry;

        Active(HttpsCertificate loaded) throws Exception {
            context = buildContext(loaded);
            fingerprint = sha256Fingerprint(loaded.chain[0].getEncoded());
            pemDigest = loaded.pemDigest;
            Instant[] dates = new Instant[loaded.chain.length];
            for (int i = 0; i < dates.length; i++) dates[i] = loaded.chain[i].getNotAfter()
                .toInstant();
            expiry = new CertificateExpiry(dates);
        }

        void warnIfExpiring(Instant now) {
            String warning = expiry.warning(now);
            if (warning != null) WawelAuth.LOG.warn(warning);
        }
    }

    private static HttpsCertificate loadOrGenerate(File stateDir) throws Exception {
        if (!stateDir.exists() && !stateDir.mkdirs()) {
            throw new IOException("Failed to create state directory: " + stateDir);
        }

        File keyFile = new File(stateDir, PRIVATE_KEY_FILE);
        File certFile = new File(stateDir, CERTIFICATE_FILE);
        if (keyFile.exists() || certFile.exists()) {
            if (!keyFile.exists() || !certFile.exists()) {
                throw new IOException(
                    "Incomplete HTTPS certificate in " + stateDir
                        + ": delete both "
                        + PRIVATE_KEY_FILE
                        + " and "
                        + CERTIFICATE_FILE
                        + " to regenerate.");
            }
            PrivateKey privateKey = loadPrivateKey(keyFile);
            X509Certificate certificate = loadCertificate(certFile);
            OwnerOnlyFileIO.restrictToOwner(keyFile);
            List<SubjectAltName> requiredNames = collectSubjectAltNames();
            List<SubjectAltName> missingNames = missingSubjectAltNames(certificate, requiredNames);
            if (!missingNames.isEmpty()) {
                confirmCertificateRegeneration(stateDir, keyFile, certFile, certificate, requiredNames, missingNames);
                File backupDir = backupExistingCertificateFiles(stateDir, keyFile, certFile);
                certificate = createSelfSignedCertificate(privateKey, certificate.getPublicKey(), requiredNames);
                writeCertificateAtomically(certFile, certificate.getEncoded());
                WawelAuth.LOG.warn(
                    "Regenerated same-port HTTPS certificate with updated SANs. Previous certificate backup: {}",
                    backupDir.getAbsolutePath());
            }
            return new HttpsCertificate(privateKey, certificate);
        }

        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        X509Certificate certificate = createSelfSignedCertificate(pair, collectSubjectAltNames());

        OwnerOnlyFileIO.writeNewOwnerOnly(
            keyFile,
            pair.getPrivate()
                .getEncoded());
        writeCertificateAtomically(certFile, certificate.getEncoded());
        WawelAuth.LOG.info("Generated same-port HTTPS certificate in {}", stateDir.getAbsolutePath());
        return new HttpsCertificate(pair.getPrivate(), certificate);
    }

    private static SSLContext buildContext(HttpsCertificate loaded) throws Exception {
        KeyStore keyStore = KeyStore.getInstance(KeyStore.getDefaultType());
        keyStore.load(null, KEY_PASSWORD);
        keyStore.setKeyEntry("wawelauth-https", loaded.privateKey, KEY_PASSWORD, loaded.chain);

        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(keyStore, KEY_PASSWORD);

        SSLContext context = SSLContext.getInstance("TLS");
        context.init(kmf.getKeyManagers(), null, null);
        return context;
    }

    private static PrivateKey loadPrivateKey(File file) throws Exception {
        byte[] der = Files.readAllBytes(file.toPath());
        return KeyFactory.getInstance("RSA")
            .generatePrivate(new PKCS8EncodedKeySpec(der));
    }

    private static X509Certificate loadCertificate(File file) throws Exception {
        CertificateFactory factory = CertificateFactory.getInstance("X.509");
        try (ByteArrayInputStream in = new ByteArrayInputStream(Files.readAllBytes(file.toPath()))) {
            return (X509Certificate) factory.generateCertificate(in);
        }
    }

    private static X509Certificate createSelfSignedCertificate(KeyPair keyPair, List<SubjectAltName> names)
        throws Exception {
        return createSelfSignedCertificate(keyPair.getPrivate(), keyPair.getPublic(), names);
    }

    private static X509Certificate createSelfSignedCertificate(PrivateKey privateKey, PublicKey publicKey,
        List<SubjectAltName> names) throws Exception {
        long now = System.currentTimeMillis();
        Date notBefore = new Date(now - 5L * 60L * 1000L);
        Date notAfter = new Date(now + CERT_VALIDITY_MS);
        BigInteger serial = new BigInteger(159, new SecureRandom()).abs();
        X500Name name = new X500Name("CN=WawelAuth Same-Port HTTPS");

        JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
            name,
            serial,
            notBefore,
            notAfter,
            name,
            publicKey);
        builder.addExtension(
            Extension.keyUsage,
            false,
            new KeyUsage(KeyUsage.digitalSignature | KeyUsage.keyEncipherment));
        builder.addExtension(Extension.extendedKeyUsage, false, new ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth));
        if (!names.isEmpty()) {
            GeneralName[] generalNames = new GeneralName[names.size()];
            for (int i = 0; i < names.size(); i++) {
                generalNames[i] = names.get(i)
                    .toGeneralName();
            }
            builder.addExtension(Extension.subjectAlternativeName, false, new GeneralNames(generalNames));
        }

        ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA").build(privateKey);
        X509CertificateHolder holder = builder.build(signer);
        return new JcaX509CertificateConverter().getCertificate(holder);
    }

    private static List<SubjectAltName> collectSubjectAltNames() {
        Set<String> hosts = new LinkedHashSet<>();
        hosts.add("localhost");
        hosts.add("127.0.0.1");
        hosts.add("::1");

        ServerConfig config = Config.server();
        addHost(hosts, config.getPublicBaseUrl());
        addHost(hosts, config.getEffectiveApiRoot());
        addHost(hosts, config.getServerAddress());

        List<SubjectAltName> names = new ArrayList<>();
        for (String host : hosts) {
            SubjectAltName name = subjectAltName(host);
            if (name != null) {
                names.add(name);
            }
        }
        return names;
    }

    static SubjectAltName subjectAltName(String host) {
        if (host == null) return null;
        String trimmed = host.trim();
        if (trimmed.isEmpty()) return null;
        return new SubjectAltName(isIpLiteral(trimmed) ? GeneralName.iPAddress : GeneralName.dNSName, trimmed);
    }

    private static boolean isIpLiteral(String value) {
        return value.indexOf(':') >= 0 || value.matches("\\d+\\.\\d+\\.\\d+\\.\\d+");
    }

    private static void addHost(Set<String> hosts, String value) {
        String host = extractHost(value);
        if (host != null) {
            hosts.add(host);
        }
    }

    private static String extractHost(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        if (trimmed.isEmpty()) return null;
        try {
            URI uri = trimmed.contains("://") ? new URI(trimmed) : new URI("http://" + trimmed);
            String host = uri.getHost();
            if (host != null && !host.trim()
                .isEmpty()) {
                return host.trim();
            }
        } catch (Exception ignored) {}

        String host = trimmed;
        int slash = host.indexOf('/');
        if (slash >= 0) {
            host = host.substring(0, slash);
        }
        if (host.startsWith("[") && host.contains("]")) {
            return host.substring(1, host.indexOf(']'));
        }
        int colon = host.lastIndexOf(':');
        if (colon > 0 && host.indexOf(':') == colon) {
            host = host.substring(0, colon);
        }
        return host.isEmpty() ? null : host;
    }

    private static String[] filterSupportedProtocols(String[] supported) {
        List<String> allowed = new ArrayList<>();
        Collections.addAll(allowed, supported);
        List<String> selected = new ArrayList<>();
        if (allowed.contains("TLSv1.3")) selected.add("TLSv1.3");
        if (allowed.contains("TLSv1.2")) selected.add("TLSv1.2");
        return selected.isEmpty() ? supported : selected.toArray(new String[selected.size()]);
    }

    private static String sha256Fingerprint(byte[] data) throws GeneralSecurityException {
        byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(data);
        String hex = HexUtil.bytesToHex(digest)
            .toUpperCase(Locale.ROOT);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < hex.length(); i += 2) {
            if (out.length() > 0) {
                out.append(':');
            }
            out.append(hex, i, i + 2);
        }
        return out.toString();
    }

    private static List<SubjectAltName> missingSubjectAltNames(X509Certificate certificate,
        List<SubjectAltName> requiredNames) throws CertificateParsingException {
        List<SubjectAltName> missing = new ArrayList<>();
        Collection<List<?>> existingNames = certificate.getSubjectAlternativeNames();
        for (SubjectAltName required : requiredNames) {
            if (!containsSubjectAltName(existingNames, required)) {
                missing.add(required);
            }
        }
        return missing;
    }

    private static boolean containsSubjectAltName(Collection<List<?>> existingNames, SubjectAltName required) {
        if (existingNames == null) {
            return false;
        }
        for (List<?> entry : existingNames) {
            if (entry == null || entry.size() < 2 || !(entry.get(0) instanceof Integer)) {
                continue;
            }
            int type = ((Integer) entry.get(0)).intValue();
            Object value = entry.get(1);
            if (value != null && required.matches(type, String.valueOf(value))) {
                return true;
            }
        }
        return false;
    }

    private static void confirmCertificateRegeneration(File stateDir, File keyFile, File certFile,
        X509Certificate certificate, List<SubjectAltName> requiredNames, List<SubjectAltName> missingNames)
        throws GeneralSecurityException {
        String fingerprint = sha256Fingerprint(certificate.getEncoded());
        String message = "WawelAuth same-port HTTPS certificate does not cover the current configured hostnames.\n\n"
            + "Certificate: "
            + certFile.getAbsolutePath()
            + "\n"
            + "Private key: "
            + keyFile.getAbsolutePath()
            + "\n"
            + "Current certificate fingerprint SHA-256: "
            + fingerprint
            + "\n"
            + "Missing SAN entries: "
            + formatSubjectAltNames(missingNames)
            + "\n"
            + "Required SAN entries: "
            + formatSubjectAltNames(requiredNames)
            + "\n\n"
            + "Confirm to back up the existing HTTPS certificate files under:\n"
            + new File(stateDir, "https-certificate-backups").getAbsolutePath()
            + "\n"
            + "and regenerate the self-signed certificate using the existing HTTPS private key.\n"
            + "Cancel to abort server startup.";

        WawelAuth.LOG.error("============================================================");
        WawelAuth.LOG.error("WawelAuth same-port HTTPS certificate SANs are stale.");
        WawelAuth.LOG.error("Certificate: {}", certFile.getAbsolutePath());
        WawelAuth.LOG.error("Current certificate fingerprint SHA-256: {}", fingerprint);
        WawelAuth.LOG.error("Missing SAN entries: {}", formatSubjectAltNames(missingNames));
        WawelAuth.LOG.error("Required SAN entries: {}", formatSubjectAltNames(requiredNames));
        WawelAuth.LOG.error("Confirm the FML prompt to regenerate, or cancel to abort startup.");
        WawelAuth.LOG.error("============================================================");

        if (!confirmStartupQuery(message)) {
            WawelAuth.LOG.error("WawelAuth HTTPS certificate regeneration was cancelled; aborting server startup.");
            StartupQuery.abort();
        }
    }

    private static boolean confirmStartupQuery(String message) {
        String queryResult = System.getProperty("fml.queryResult");
        if (queryResult != null) {
            WawelAuth.LOG.info(
                "Using fml.queryResult={} to answer WawelAuth HTTPS certificate regeneration prompt.",
                queryResult);
            if ("confirm".equalsIgnoreCase(queryResult)) {
                return true;
            }
            if ("cancel".equalsIgnoreCase(queryResult)) {
                return false;
            }
            WawelAuth.LOG.warn("Invalid fml.queryResult value '{}'; expected confirm or cancel.", queryResult);
        }
        return StartupQuery.confirm(message);
    }

    private static File backupExistingCertificateFiles(File stateDir, File keyFile, File certFile) throws IOException {
        File backupRoot = new File(stateDir, "https-certificate-backups");
        Files.createDirectories(backupRoot.toPath());

        String timestamp = new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date());
        File backupDir = createUniqueBackupDir(backupRoot, timestamp);

        OwnerOnlyFileIO.writeNewOwnerOnly(new File(backupDir, PRIVATE_KEY_FILE), Files.readAllBytes(keyFile.toPath()));
        Files.write(new File(backupDir, CERTIFICATE_FILE).toPath(), Files.readAllBytes(certFile.toPath()));
        return backupDir;
    }

    private static File createUniqueBackupDir(File backupRoot, String timestamp) throws IOException {
        for (int i = 1; i <= 1000; i++) {
            String name = i == 1 ? timestamp : timestamp + "-" + i;
            File backupDir = new File(backupRoot, name);
            try {
                Files.createDirectory(backupDir.toPath());
                return backupDir;
            } catch (FileAlreadyExistsException e) {
                continue;
            }
        }
        throw new IOException("Failed to allocate unique HTTPS certificate backup directory under " + backupRoot);
    }

    private static void writeCertificateAtomically(File certFile, byte[] encoded) throws IOException {
        File parent = certFile.getParentFile();
        File tmpFile = File.createTempFile(certFile.getName(), ".tmp", parent);
        Files.write(tmpFile.toPath(), encoded);
        try {
            Files.move(
                tmpFile.toPath(),
                certFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmpFile.toPath(), certFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmpFile.toPath());
        }
    }

    private static String formatSubjectAltNames(List<SubjectAltName> names) {
        if (names == null || names.isEmpty()) {
            return "<none>";
        }
        StringBuilder out = new StringBuilder();
        for (SubjectAltName name : names) {
            if (out.length() > 0) {
                out.append(", ");
            }
            out.append(name.display());
        }
        return out.toString();
    }

    private static String normalizeSubjectAltNameValue(int type, String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        if (type == GeneralName.iPAddress) {
            try {
                return InetAddress.getByName(trimmed)
                    .getHostAddress()
                    .toLowerCase(Locale.ROOT);
            } catch (Exception ignored) {
                return trimmed.toLowerCase(Locale.ROOT);
            }
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    static final class SubjectAltName {

        final int type;
        final String value;
        final String normalizedValue;

        SubjectAltName(int type, String value) {
            this.type = type;
            this.value = value;
            this.normalizedValue = normalizeSubjectAltNameValue(type, value);
        }

        GeneralName toGeneralName() {
            return new GeneralName(type, value);
        }

        boolean matches(int otherType, String otherValue) {
            if (type != otherType) return false;
            if (type != GeneralName.dNSName)
                return normalizedValue.equals(normalizeSubjectAltNameValue(otherType, otherValue));
            // RFC 9525 section 6.3. Only a complete first DNS label can be a wildcard.
            int dot = normalizedValue.indexOf('.');
            if (otherValue.indexOf('*') < 0) return normalizedValue.equalsIgnoreCase(otherValue);
            return dot > 0 && otherValue.startsWith("*.")
                && otherValue.lastIndexOf('*') == 0
                && otherValue.substring(1)
                    .equalsIgnoreCase(normalizedValue.substring(dot));
        }

        String display() {
            return (type == GeneralName.iPAddress ? "IP:" : "DNS:") + value;
        }
    }
}
