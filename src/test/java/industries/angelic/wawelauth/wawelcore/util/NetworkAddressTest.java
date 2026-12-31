package industries.angelic.wawelauth.wawelcore.util;

import org.junit.Assert;
import org.junit.Test;

public class NetworkAddressTest {

    @Test
    public void normalizesOptionalEndpointsWithoutRewritingExplicitHttp() {
        Assert.assertNull(NetworkAddress.normalizeHttpUrl(null));
        Assert.assertNull(NetworkAddress.normalizeHttpUrl("  "));
        Assert.assertEquals("https://example.invalid/API", NetworkAddress.normalizeHttpUrl(" example.invalid/API/// "));
        Assert.assertEquals("http://localhost:8080", NetworkAddress.normalizeHttpUrl("http://localhost:8080/"));
        Assert.assertEquals("https://example.invalid", NetworkAddress.normalizeHttpUrl("https://example.invalid"));
    }

    @Test
    public void formatsAddressWithAtMostOnePairOfIpv6Brackets() {
        Assert.assertEquals("[::1]:25565", NetworkAddress.formatHostPort("::1", 25565));
        Assert.assertEquals("[::1]:25565", NetworkAddress.formatHostPort("[::1]", 25565));
        Assert.assertEquals("[::1]", NetworkAddress.formatHostPort("::1", 0));
        Assert.assertEquals("localhost", NetworkAddress.formatHostPort("localhost", -1));
        Assert.assertEquals("127.0.0.1:80", NetworkAddress.formatHostPort("127.0.0.1", 80));
        Assert.assertNull(NetworkAddress.formatHostPort(null, 80));
    }
}
