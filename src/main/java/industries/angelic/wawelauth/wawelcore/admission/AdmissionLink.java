package industries.angelic.wawelauth.wawelcore.admission;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.UnknownHostException;

/** Require a specific private game listener and proxy peer. The operator isolates these addresses on a private link. */
public final class AdmissionLink {

    final InetAddress listener;
    final InetAddress proxy;

    public AdmissionLink(String bind, String source) {
        listener = address(bind);
        if (source == null && !listener.isLoopbackAddress())
            throw new IllegalStateException("Set wawelauth.proxyAddress to the proxy's private game address");
        proxy = source == null ? listener : address(source);
        if (listener.isLoopbackAddress() != proxy.isLoopbackAddress()
            || listener.getAddress().length != proxy.getAddress().length
            || (!listener.isLoopbackAddress() && listener.equals(proxy)))
            throw new IllegalStateException("Expected a separate proxy on the same private address family");
    }

    static InetAddress address(String value) {
        // Disallow hostnames, scopes, short IPv4 forms and mapped addresses before using the JDK literal parser.
        boolean v6 = value != null && value.contains(":");
        if (value == null || !(v6 ? value.matches("[0-9a-fA-F:]+") : value.matches("[0-9]{1,3}([.][0-9]{1,3}){3}")))
            throw new IllegalStateException("Expected a numeric admission address");
        InetAddress address;
        try {
            address = InetAddress.getByName(value);
        } catch (UnknownHostException invalid) {
            throw new IllegalStateException("Invalid admission address", invalid);
        }
        if (v6 && address.getAddress().length != 16)
            throw new IllegalStateException("Mapped addresses are unsupported");
        if (!v6 && !address.getHostAddress()
            .equals(value)) throw new IllegalStateException("Ambiguous IPv4 address");
        byte[] bytes = address.getAddress();
        if (address.isLoopbackAddress() || (bytes.length == 4 && address.isSiteLocalAddress())
            || (bytes.length == 16 && (bytes[0] & 0xfe) == 0xfc)) return address;
        throw new IllegalStateException("Proxy backend requires loopback or private addresses");
    }

    public boolean accepts(SocketAddress local, SocketAddress remote) {
        return local instanceof InetSocketAddress && remote instanceof InetSocketAddress
            && listener.equals(((InetSocketAddress) local).getAddress())
            && proxy.equals(((InetSocketAddress) remote).getAddress());
    }
}
