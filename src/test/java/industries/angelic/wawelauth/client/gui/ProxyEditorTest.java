package industries.angelic.wawelauth.client.gui;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.wawelclient.data.ProviderProxySettings;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxyType;

public class ProxyEditorTest {

    @Test
    public void testingDoesNotEnableTheSavedConfiguration() {
        ProxyEditor draft = new ProxyEditor(false, ProviderProxyType.SOCKS, " example.test:1080 ", "", " user ", "");
        ProviderProxySettings probe = draft.settings(true, "invalid");
        Assert.assertTrue(probe.isEnabled());
        Assert.assertEquals("example.test", probe.getHost());
        Assert.assertEquals(Integer.valueOf(1080), probe.getPort());
        Assert.assertEquals(ProviderProxyType.SOCKS, probe.getType());
        Assert.assertEquals("user", probe.getUsername());
        Assert.assertNull(probe.getPassword());
        Assert.assertFalse(
            draft.settings(false, "invalid")
                .isEnabled());
        Assert.assertFalse(
            ProxyEditor.from(null)
                .settings(true, "invalid")
                .isEnabled());
    }

    @Test
    public void explicitPortOverridesAnEmbeddedPortWithoutSplittingBareIpv6() {
        ProviderProxySettings settings = parse("[2001:db8::7]:8081", "8080");
        Assert.assertEquals("2001:db8::7", settings.getHost());
        Assert.assertEquals(Integer.valueOf(8080), settings.getPort());
        Assert.assertEquals(Integer.valueOf(8081), parse("[::1]:8081", "").getPort());
        Assert.assertEquals("::1", parse("[::1]", "").getHost());
        Assert.assertEquals("::1", parse("::1", "").getHost());
        Assert.assertNull(parse("2001:db8::8080", "").getPort());
        Assert.assertEquals(Integer.valueOf(65535), parse("proxy.test", "65535").getPort());
    }

    @Test
    public void incompleteDraftIsDirtyAndInvalidPortCannotBeApplied() {
        ProxyEditor original = ProxyEditor.from(null);
        ProxyEditor draft = new ProxyEditor(false, ProviderProxyType.HTTP, "", "bad", "", "");
        Assert.assertTrue(draft.differsFrom(original));
        IllegalArgumentException error = Assert
            .assertThrows(IllegalArgumentException.class, () -> draft.settings(false, "localized error"));
        Assert.assertEquals("localized error", error.getMessage());
        Assert.assertEquals(
            "invalid",
            Assert.assertThrows(IllegalArgumentException.class, () -> parse("[::1]:0", ""))
                .getMessage());
        Assert.assertThrows(IllegalArgumentException.class, () -> parse("proxy.test:65536", ""));
        Assert.assertThrows(IllegalArgumentException.class, () -> parse("proxy.test:bad", "8080"));
    }

    @Test
    public void savedDraftDoesNotFollowLaterChangesToTheSettingsObject() {
        ProviderProxySettings settings = parse("proxy.test", "8080");
        ProxyEditor saved = ProxyEditor.from(settings);
        settings.setPassword("changed");
        Assert.assertTrue(saved.differsFrom(ProxyEditor.from(settings)));
        Assert.assertNull(
            saved.settings(false, "invalid")
                .getPassword());
        Assert.assertFalse(
            saved.differsFrom(new ProxyEditor(true, ProviderProxyType.HTTP, " proxy.test ", "8080", "", "")));
    }

    private static ProviderProxySettings parse(String host, String port) {
        return new ProxyEditor(true, ProviderProxyType.HTTP, host, port, null, null).settings(false, "invalid");
    }
}
