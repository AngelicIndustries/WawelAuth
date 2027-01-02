package industries.angelic.wawelauth.wawelserver;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.wawelcore.config.FallbackServer;

public class ProviderLookupTest {

    @Test
    public void qualifiedNamesLeaveSelectorsAndPlainNamesToTheHost() {
        Assert.assertNull(QualifiedName.parse(null));
        Assert.assertNull(QualifiedName.parse("@a"));
        Assert.assertNull(QualifiedName.parse("Alex"));
        Assert.assertNull(QualifiedName.parse("Alex@"));
        var name = QualifiedName.parse(" Alex@LocalAuth ");
        Assert.assertEquals("Alex", name.username);
        Assert.assertTrue(QualifiedName.isLocalAlias(name.providerName));
        Assert.assertFalse(QualifiedName.isLocalAlias("Example"));
    }

    @Test
    public void sessionOnlyMicrosoftConfigUsesTheBulkNameService() {
        var provider = new FallbackServer();
        provider.setSessionServerUrl("https://sessionserver.mojang.com/");
        Assert.assertEquals(
            "https://api.minecraftservices.com/minecraft/profile/lookup/bulk/byname",
            ProviderLookup.candidateUrls(provider)
                .get(0));
        provider.setServicesUrl("https://explicit.example");
        Assert.assertEquals(
            "https://explicit.example/minecraft/profile/lookup/bulk/byname",
            ProviderLookup.candidateUrls(provider)
                .get(0));
    }

    @Test
    public void providerDisplayNameDoesNotSelectMicrosoftEndpoints() {
        var provider = new FallbackServer();
        provider.setName("Microsoft");
        provider.setSessionServerUrl("https://other.example/sessionserver");
        provider.setApiRoot("https://other.example/auth");
        var urls = ProviderLookup.candidateUrls(provider);
        Assert.assertEquals("https://other.example/auth/api/profiles/minecraft", urls.get(0));
        for (String url : urls) Assert.assertTrue(url.startsWith("https://other.example/"));
    }
}
