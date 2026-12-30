package industries.angelic.wawelauth.wawelcore.admission;

import java.net.InetSocketAddress;

import org.junit.Assert;
import org.junit.Test;

public class AdmissionLinkTest {

    private static InetSocketAddress socket(String address) {
        return new InetSocketAddress(address, 25565);
    }

    @Test
    public void exactTransportEndpointsAreRequired() {
        AdmissionLink network = new AdmissionLink("10.20.0.2", "10.20.0.1");
        Assert.assertTrue(network.accepts(socket("10.20.0.2"), socket("10.20.0.1")));
        Assert.assertFalse(network.accepts(socket("10.20.0.3"), socket("10.20.0.1")));
        Assert.assertFalse(network.accepts(socket("10.20.0.2"), socket("10.20.0.3")));
        Assert.assertFalse(network.accepts(null, socket("10.20.0.1")));
        Assert.assertFalse(network.accepts(socket("10.20.0.2"), InetSocketAddress.createUnresolved("10.20.0.1", 1234)));
    }

    @Test
    public void onlyLoopbackHasAnImplicitPeer() {
        Assert.assertTrue(new AdmissionLink("127.0.0.1", null).accepts(socket("127.0.0.1"), socket("127.0.0.1")));
        Assert.assertTrue(new AdmissionLink("fd00::2", "fd00::1").accepts(socket("fd00::2"), socket("fd00::1")));
        for (String source : new String[] { null, "10.0.0.2", "127.0.0.1", "192.0.2.1", "::", "fd00::1",
            "proxy.test" }) {
            Assert.assertThrows(IllegalStateException.class, () -> new AdmissionLink("10.0.0.2", source));
        }
    }

    @Test
    public void rejectsAmbiguousAddressesEvenIfTheJdkWouldTreatThemAsLoopback() {
        for (String address : new String[] { "127.1", "127.0.0.01", "::ffff:7f00:1", "::ffff:127.0.0.1", "::1%lo" }) {
            Assert.assertThrows(IllegalStateException.class, () -> new AdmissionLink(address, null));
        }
    }

    @Test
    public void publicAndWildcardListenersAreRefused() {
        for (String bind : new String[] { "", "0.0.0.0", "::", "localhost", "192.0.2.2", "fe80::2", "2001:db8::2" }) {
            Assert.assertThrows(IllegalStateException.class, () -> new AdmissionLink(bind, "10.0.0.1"));
        }
    }
}
