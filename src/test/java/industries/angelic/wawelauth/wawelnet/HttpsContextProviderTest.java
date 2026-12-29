package industries.angelic.wawelauth.wawelnet;

import java.io.File;
import java.io.FileInputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

import javax.net.ssl.SSLEngine;

import org.bouncycastle.asn1.x509.GeneralName;
import org.junit.After;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import industries.angelic.wawelauth.Config;
import industries.angelic.wawelauth.wawelcore.config.ServerConfig;

public class HttpsContextProviderTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @After
    public void stopHttps() {
        HttpsContextProvider.shutdown();
    }

    @Test
    public void wildcardCoversOnlyOneCompleteDnsLabel() {
        HttpsContextProvider.SubjectAltName mc = HttpsContextProvider.subjectAltName("Mc.example.test");
        Assert.assertTrue(mc.matches(GeneralName.dNSName, "*.EXAMPLE.test"));
        Assert.assertTrue(mc.matches(GeneralName.dNSName, "mc.example.test"));
        for (String invalid : Arrays
            .asList("m*.example.test", "*.*.test", "mc.*.test", "*example.test", "*.test", "*", "*.other.test"))
            Assert.assertFalse(invalid, mc.matches(GeneralName.dNSName, invalid));
        for (String host : Arrays.asList("example.test", "otherexample.test", "mc.eu.example.test")) Assert.assertFalse(
            host,
            HttpsContextProvider.subjectAltName(host)
                .matches(GeneralName.dNSName, "*.example.test"));
        HttpsContextProvider.SubjectAltName ip = HttpsContextProvider.subjectAltName("127.0.0.1");
        Assert.assertTrue(ip.matches(GeneralName.iPAddress, "127.0.0.1"));
        Assert.assertFalse(ip.matches(GeneralName.dNSName, "*.0.0.1"));
        Assert.assertFalse(ip.matches(GeneralName.dNSName, "127.0.0.1"));
    }

    @Test
    public void earliestExpiryWarnsDailyAndImmediatelyAtExpiration() {
        Instant expiry = Instant.parse("2030-02-03T02:00:00Z");
        CertificateExpiry schedule = new CertificateExpiry(expiry.plus(90, ChronoUnit.DAYS), expiry);
        Instant threshold = expiry.minus(30, ChronoUnit.DAYS);
        Assert.assertNull(schedule.warning(threshold.minusSeconds(1)));
        Assert.assertTrue(
            schedule.warning(threshold)
                .contains("issuer certificate at chain index 1"));
        Assert.assertNull(schedule.warning(threshold.plusSeconds(20)));
        Assert.assertTrue(
            schedule.warning(threshold.plus(1, ChronoUnit.DAYS))
                .contains(expiry.toString()));
        Assert.assertNotNull(schedule.warning(expiry.minusSeconds(1)));
        Assert.assertTrue(
            schedule.warning(expiry)
                .contains("expired"));
        Assert.assertNull(schedule.warning(expiry.plusSeconds(1)));
        Assert.assertTrue(
            new CertificateExpiry(expiry).warning(expiry)
                .contains("server certificate expired"));
    }

    @Test
    public void createsServerSslEngineAndPersistsCertificate() throws Exception {
        File configDir = temp.newFolder("wawelauth");
        ServerConfig serverConfig = new ServerConfig();
        serverConfig.setPublicBaseUrl("https://127.0.0.1:25565");
        serverConfig.setServerAddress("127.0.0.1:25565");

        setStatic(Config.class, "dataConfigDir", configDir);
        setStatic(Config.class, "serverConfig", serverConfig);
        HttpsContextProvider.prepareForStartup();

        SSLEngine engine = HttpsContextProvider.newServerEngine();

        Assert.assertFalse(engine.getUseClientMode());
        Assert.assertNotNull(HttpsContextProvider.getCertificateFingerprint());
        Assert.assertTrue(new File(configDir, "data/https-private.der").isFile());
        Assert.assertTrue(new File(configDir, "data/https-cert.der").isFile());
        HttpsContextProvider.startMonitoring();
        HttpsContextProvider.startMonitoring();
        HttpsContextProvider.shutdown();
        Assert.assertThrows(IllegalStateException.class, HttpsContextProvider::newServerEngine);
    }

    @Test
    public void regeneratesStaleCertificateAfterConfirmationAndBacksUpOldFiles() throws Exception {
        File configDir = temp.newFolder("wawelauth-stale");
        ServerConfig serverConfig = new ServerConfig();
        serverConfig.setPublicBaseUrl("https://old.example.test:25565");
        serverConfig.setServerAddress("old.example.test:25565");

        setStatic(Config.class, "dataConfigDir", configDir);
        setStatic(Config.class, "serverConfig", serverConfig);
        HttpsContextProvider.shutdown();

        HttpsContextProvider.prepareForStartup();

        File dataDir = new File(configDir, "data");
        File privateKeyFile = new File(dataDir, "https-private.der");
        File certFile = new File(dataDir, "https-cert.der");
        byte[] oldCertBytes = Files.readAllBytes(certFile.toPath());

        serverConfig.setPublicBaseUrl("https://new.example.test:25565");
        serverConfig.setServerAddress("new.example.test:25565");
        HttpsContextProvider.shutdown();

        String previousQueryResult = System.getProperty("fml.queryResult");
        System.setProperty("fml.queryResult", "confirm");
        try {
            HttpsContextProvider.prepareForStartup();
        } finally {
            if (previousQueryResult == null) {
                System.clearProperty("fml.queryResult");
            } else {
                System.setProperty("fml.queryResult", previousQueryResult);
            }
        }

        byte[] newCertBytes = Files.readAllBytes(certFile.toPath());
        Assert.assertFalse(Arrays.equals(oldCertBytes, newCertBytes));
        Assert.assertTrue(hasDnsSubjectAltName(loadCertificate(certFile), "new.example.test"));

        File backupRoot = new File(dataDir, "https-certificate-backups");
        File[] backups = backupRoot.listFiles(File::isDirectory);
        Assert.assertNotNull(backups);
        Assert.assertEquals(1, backups.length);
        Assert.assertTrue(new File(backups[0], privateKeyFile.getName()).isFile());
        Assert.assertArrayEquals(oldCertBytes, Files.readAllBytes(new File(backups[0], certFile.getName()).toPath()));
    }

    @Test
    public void externalCertificateIsExplicitAndOnlyReplacedAfterValidation() throws Exception {
        File dir = temp.newFolder("external");
        File pem = new File(dir, "https");
        Assert.assertTrue(pem.mkdir());
        ServerConfig config = new ServerConfig();
        config.setPublicBaseUrl("https://mc.example.test:25565");
        setStatic(Config.class, "dataConfigDir", dir);
        setStatic(Config.class, "serverConfig", config);
        HttpsContextProvider.shutdown();
        config.getHttp()
            .setUseExternalCertificate(true);
        config.getHttp()
            .setHttpsEnabled(false);
        Assert.assertThrows(IllegalStateException.class, config::validateOrThrow);
        config.getHttp()
            .setHttpsEnabled(true);
        Assert.assertThrows(RuntimeException.class, HttpsContextProvider::prepareForStartup);
        Assert.assertFalse(new File(dir, "data/https-private.der").exists());

        // Use the built-in generator as a source of two independent, matching pairs.
        config.getHttp()
            .setUseExternalCertificate(false);
        HttpsContextProvider.prepareForStartup();
        Assert.assertThrows(IllegalStateException.class, HttpsContextProvider::reloadExternal);
        String first = HttpsContextProvider.getCertificateFingerprint();
        writePem(pem, "fullchain.pem", "CERTIFICATE", new File(dir, "data/https-cert.der"));
        writePem(pem, "privkey.pem", "PRIVATE KEY", new File(dir, "data/https-private.der"));
        HttpsContextProvider.shutdown();
        File other = temp.newFolder("second");
        setStatic(Config.class, "dataConfigDir", other);
        HttpsContextProvider.prepareForStartup();
        String second = HttpsContextProvider.getCertificateFingerprint();

        HttpsContextProvider.shutdown();
        setStatic(Config.class, "dataConfigDir", dir);
        config.getHttp()
            .setUseExternalCertificate(true);
        HttpsContextProvider.prepareForStartup();
        Assert.assertEquals(first, HttpsContextProvider.getCertificateFingerprint());
        Instant now = Instant.now();
        Path key = new File(pem, "privkey.pem").toPath();
        byte[] original = Files.readAllBytes(key);
        Files.delete(key);
        HttpsContextProvider.checkCertificate(now);
        Assert.assertEquals(first, HttpsContextProvider.getCertificateFingerprint());
        Files.write(key, original);
        HttpsContextProvider.checkCertificate(now);
        Assert.assertEquals(first, HttpsContextProvider.getCertificateFingerprint());
        writePem(pem, "privkey.pem", "PRIVATE KEY", new File(other, "data/https-private.der"));
        HttpsContextProvider.checkCertificate(now);
        Assert.assertThrows(java.security.cert.CertificateException.class, HttpsContextProvider::reloadExternal);
        Assert.assertEquals(first, HttpsContextProvider.getCertificateFingerprint());
        writePem(pem, "fullchain.pem", "CERTIFICATE", new File(other, "data/https-cert.der"));
        config.setPublicBaseUrl("https://another.example.test");
        Assert.assertThrows(java.io.IOException.class, HttpsContextProvider::reloadExternal);
        Assert.assertEquals(first, HttpsContextProvider.getCertificateFingerprint());
        config.setPublicBaseUrl("https://mc.example.test:25565");
        HttpsContextProvider.checkCertificate(now);
        Assert.assertEquals(second, HttpsContextProvider.getCertificateFingerprint());
        Assert.assertEquals(second, HttpsContextProvider.reloadExternal());
        Assert.assertNotEquals(first, second);
        Assert.assertEquals(second, HttpsContextProvider.getCertificateFingerprint());
    }

    private static void writePem(File pem, String name, String type, File source) throws Exception {
        try (org.bouncycastle.util.io.pem.PemWriter writer = new org.bouncycastle.util.io.pem.PemWriter(
            Files.newBufferedWriter(new File(pem, name).toPath()))) {
            writer.writeObject(new org.bouncycastle.util.io.pem.PemObject(type, Files.readAllBytes(source.toPath())));
        }
    }

    private static X509Certificate loadCertificate(File file) throws Exception {
        CertificateFactory factory = CertificateFactory.getInstance("X.509");
        try (FileInputStream in = new FileInputStream(file)) {
            return (X509Certificate) factory.generateCertificate(in);
        }
    }

    private static boolean hasDnsSubjectAltName(X509Certificate certificate, String host) throws Exception {
        Collection<List<?>> names = certificate.getSubjectAlternativeNames();
        if (names == null) {
            return false;
        }
        for (List<?> entry : names) {
            if (entry.size() >= 2 && Integer.valueOf(2)
                .equals(entry.get(0)) && host.equalsIgnoreCase(String.valueOf(entry.get(1)))) {
                return true;
            }
        }
        return false;
    }

    private static void setStatic(Class<?> owner, String fieldName, Object value) throws Exception {
        Field field = owner.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(null, value);
    }
}
