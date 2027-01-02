package industries.angelic.wawelauth.client;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.client.gui.ServerLink;

public class WindowDropHandlerTest {

    private static final String ADD = "wawelauth-server://add?name=Test%20%26%20Play&address=";

    @Test
    public void confirmationUsesTheDecodedWebPagePayload() {
        ServerLink request = ServerLink.parse(ADD + "%5B%3A%3A1%5D%3A25565");
        Assert.assertEquals("Test & Play", request.name);
        Assert.assertEquals("[::1]:25565", request.address);
    }

    @Test
    public void ignoreUnrelatedOrIncompleteDrops() {
        Assert.assertNull(ServerLink.parse("https://example.org"));
        Assert.assertNull(ServerLink.parse("wawelauth-server://join?name=Test&address=example.org"));
        Assert.assertNull(ServerLink.parse(ADD));
        Assert.assertNull(ServerLink.parse(ADD + "%"));
    }

    @Test
    public void standaloneConfirmationRequiresAVisibleBoundedAddress() {
        for (String address : new String[] { "%C2%A7kexample.org", "one%0Atwo", "one%00two",
            new String(new char[262]).replace('\0', 'a') }) {
            Assert.assertNull(ServerLink.parse(ADD + address));
        }
    }
}
