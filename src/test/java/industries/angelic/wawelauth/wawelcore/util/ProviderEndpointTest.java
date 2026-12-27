package industries.angelic.wawelauth.wawelcore.util;

import org.junit.Assert;
import org.junit.Test;

public class ProviderEndpointTest {

    @Test
    public void keepsPortAndRawComponents() {
        String key = ProviderEndpoint.key(" HTTPS://EXAMPLE.INVALID:443/A%2FB///?X=Y/#Frag ");
        Assert.assertEquals("https://example.invalid:443/A%2FB?X=Y/#Frag", key);
        Assert.assertEquals(key, ProviderEndpoint.key(key));
        Assert.assertNotEquals(
            ProviderEndpoint.key("https://example.invalid/A/B"),
            ProviderEndpoint.key("https://example.invalid/A%2FB"));
    }

    @Test
    public void serverConfigurationCanOmitScheme() {
        String endpoint = "https://example.invalid/Upper";
        Assert.assertEquals(endpoint, ProviderEndpoint.configuredKey("EXAMPLE.INVALID/Upper/"));
        Assert.assertEquals(endpoint, ProviderEndpoint.configuredKey("HTTPS://example.invalid/Upper"));
        Assert.assertNotEquals(endpoint, ProviderEndpoint.configuredKey("example.invalid/upper"));
    }

    @Test
    public void sessionSuffixGoesInThePath() {
        Assert.assertEquals(
            "https://example.invalid/A/sessionserver?Q=V",
            ProviderEndpoint.sessionKeyFromRoot("https://example.invalid/A/?Q=V"));
    }

    @Test
    public void noKeyForMissingOrUnusableEndpoint() {
        Assert.assertNull(ProviderEndpoint.key(null));
        Assert.assertNull(ProviderEndpoint.key("  "));
        Assert.assertNull(ProviderEndpoint.key("https://"));
        Assert.assertNull(ProviderEndpoint.key("https://bad host/"));
        Assert.assertNull(ProviderEndpoint.key("https://user@example.invalid/"));
        Assert.assertNull(ProviderEndpoint.key("file:///example"));
    }
}
