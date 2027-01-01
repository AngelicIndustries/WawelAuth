package industries.angelic.wawelauth.wawelclient;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import industries.angelic.wawelauth.wawelclient.data.ProviderProxySettings;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxyType;
import industries.angelic.wawelauth.wawelclient.http.ProviderProxySupport;
import industries.angelic.wawelauth.wawelcore.util.StringUtil;

/** Socket transport shared by the game connection, picker and editor. */
public final class GameplayProxy {

    public static final int CONNECT_TIMEOUT_MS = 10_000;

    private GameplayProxy() {}

    public static ProviderProxySettings normalizeSettings(ProviderProxySettings settings) {
        ProviderProxySettings normalized = new ProviderProxySettings();
        if (settings == null) {
            normalized.setType(ProviderProxyType.SOCKS);
            normalized.setEnabled(false);
            return normalized;
        }

        normalized.setEnabled(settings.isEnabled());
        normalized.setType(settings.getType() != null ? settings.getType() : ProviderProxyType.SOCKS);
        normalized.setHost(StringUtil.trimToNull(settings.getHost()));
        normalized.setPort(settings.getPort());
        normalized.setUsername(StringUtil.trimToNull(settings.getUsername()));
        normalized.setPassword(StringUtil.trimToNull(settings.getPassword()));
        return normalized;
    }

    public static void validateSettings(ProviderProxySettings settings) {
        if (settings == null || !settings.isEnabled()) {
            return;
        }
        if (!settings.hasEndpoint()) {
            throw new IllegalArgumentException("Proxy address and port are required.");
        }
        Integer port = settings.getPort();
        if (port == null || port.intValue() < 1 || port.intValue() > 65535) {
            throw new IllegalArgumentException("Proxy port must be between 1 and 65535.");
        }
        if (settings.getPassword() != null && settings.getUsername() == null) {
            throw new IllegalArgumentException("Proxy username is required when a proxy password is set.");
        }
    }

    public static boolean shouldUseGameplayProxy(ProviderProxySettings settings) {
        return settings != null && settings.isEnabled() && settings.hasEndpoint();
    }

    public static Socket open(InetSocketAddress target, ProviderProxySettings settings, int timeout)
        throws IOException {
        validateSettings(settings);
        Socket socket = createGameplaySocket(settings);
        try {
            connect(socket, target, null, settings, timeout);
            return socket;
        } catch (IOException | RuntimeException e) {
            socket.close();
            throw e;
        }
    }

    static Socket createGameplaySocket(ProviderProxySettings settings) {
        if (settings != null && settings.isEnabled() && settings.getType() == ProviderProxyType.SOCKS) {
            Proxy proxy = new Proxy(
                Proxy.Type.SOCKS,
                InetSocketAddress.createUnresolved(
                    settings.getHost()
                        .trim(),
                    settings.getPort()
                        .intValue()));
            return new Socket(proxy);
        }
        return new Socket();
    }

    static void connect(Socket socket, InetSocketAddress remote, SocketAddress localAddress,
        ProviderProxySettings settings, int connectTimeoutMs) throws IOException {
        if (localAddress != null) socket.bind(localAddress);
        if (settings == null || !settings.isEnabled()) {
            socket.connect(remote, connectTimeoutMs);
            return;
        }
        try (ProviderProxySupport.AuthContext ignored = ProviderProxySupport.enterAuthContext(settings)) {
            if (settings.getType() == ProviderProxyType.SOCKS) socket.connect(remote, connectTimeoutMs);
            else connectViaHttpProxy(socket, remote, settings, connectTimeoutMs);
        }
    }

    private static void connectViaHttpProxy(Socket socket, InetSocketAddress remote, ProviderProxySettings settings,
        int connectTimeoutMs) throws IOException {
        InetSocketAddress proxyAddress = new InetSocketAddress(
            settings.getHost()
                .trim(),
            settings.getPort()
                .intValue());

        socket.connect(proxyAddress, connectTimeoutMs);
        int previousTimeout = socket.getSoTimeout();
        socket.setSoTimeout(connectTimeoutMs);
        try {
            performHttpConnectHandshake(socket, remote, settings);
        } finally {
            socket.setSoTimeout(previousTimeout);
        }
    }

    private static void performHttpConnectHandshake(Socket socket, InetSocketAddress remote,
        ProviderProxySettings settings) throws IOException {
        String authority = formatAuthority(extractHost(remote), remote.getPort());
        OutputStream output = socket.getOutputStream();
        StringBuilder request = new StringBuilder();
        request.append("CONNECT ")
            .append(authority)
            .append(" HTTP/1.1\r\n")
            .append("Host: ")
            .append(authority)
            .append("\r\n")
            .append("Proxy-Connection: Keep-Alive\r\n");
        if (settings.hasCredentials()) {
            request.append("Proxy-Authorization: Basic ")
                .append(encodeBasicCredentials(settings))
                .append("\r\n");
        }
        request.append("\r\n");
        output.write(
            request.toString()
                .getBytes(StandardCharsets.ISO_8859_1));
        output.flush();

        InputStream input = socket.getInputStream();
        String statusLine = readHttpLine(input);
        if (statusLine == null || statusLine.isEmpty()) {
            throw new IOException("HTTP proxy did not return a response to CONNECT.");
        }

        while (true) {
            String headerLine = readHttpLine(input);
            if (headerLine == null) throw new IOException("Incomplete proxy response");
            if (headerLine.isEmpty()) {
                break;
            }
        }

        int statusCode = parseHttpStatusCode(statusLine);
        if (statusCode != 200) {
            throw new IOException("Unable to tunnel through proxy. Proxy returns \"" + statusLine + "\"");
        }
    }

    private static String encodeBasicCredentials(ProviderProxySettings settings) {
        String username = settings.getUsername() != null ? settings.getUsername() : "";
        String password = settings.getPassword() != null ? settings.getPassword() : "";
        return Base64.getEncoder()
            .encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8));
    }

    private static String extractHost(InetSocketAddress address) {
        // A resolved destination may have a reverse DNS name unrelated to the original server entry.
        return address.isUnresolved() ? address.getHostString()
            : address.getAddress()
                .getHostAddress();
    }

    private static String formatAuthority(String host, int port) {
        String normalizedHost = host;
        if (normalizedHost.indexOf(':') >= 0 && !normalizedHost.startsWith("[") && !normalizedHost.endsWith("]")) {
            normalizedHost = "[" + normalizedHost + "]";
        }
        return normalizedHost + ":" + port;
    }

    private static String readHttpLine(InputStream input) throws IOException {
        StringBuilder line = new StringBuilder();
        while (true) {
            int next = input.read();
            if (next < 0) {
                return line.length() == 0 ? null : line.toString();
            }
            if (next == '\n') {
                return line.toString();
            }
            if (next != '\r') {
                if (line.length() >= 8192) throw new IOException("Proxy response line too long");
                line.append((char) next);
            }
        }
    }

    private static int parseHttpStatusCode(String statusLine) throws IOException {
        int firstSpace = statusLine.indexOf(' ');
        if (firstSpace < 0) {
            throw new IOException("Invalid HTTP proxy response: " + statusLine);
        }
        int secondSpace = statusLine.indexOf(' ', firstSpace + 1);
        String code = secondSpace > firstSpace ? statusLine.substring(firstSpace + 1, secondSpace)
            : statusLine.substring(firstSpace + 1);
        try {
            return Integer.parseInt(code.trim());
        } catch (NumberFormatException e) {
            throw new IOException("Invalid HTTP proxy response: " + statusLine, e);
        }
    }

}
