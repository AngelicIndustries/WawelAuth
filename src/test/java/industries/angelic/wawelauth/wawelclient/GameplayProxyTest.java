package industries.angelic.wawelauth.wawelclient;

import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.wawelclient.data.ProviderProxySettings;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxyType;

public class GameplayProxyTest {

    @Test
    public void disabledDraftStaysDirectAndEnabledDraftRequiresAnEndpoint() throws IOException {
        ProviderProxySettings settings = GameplayProxy.normalizeSettings(null);
        Assert.assertEquals(ProviderProxyType.SOCKS, settings.getType());
        try (ServerSocket target = listener()) {
            InetSocketAddress address = (InetSocketAddress) target.getLocalSocketAddress();
            try (Socket socket = GameplayProxy.open(address, settings, 2000); Socket peer = target.accept()) {
                Assert.assertEquals(socket.getLocalPort(), peer.getPort());
            }
            settings.setEnabled(true);
            Assert.assertThrows(IllegalArgumentException.class, () -> GameplayProxy.open(address, settings, 2000));
        }
    }

    @Test
    public void httpConnectUsesRequestedDestinationAndPropagatesRefusal() throws Exception {
        for (boolean allowed : new boolean[] { true, false }) {
            try (ServerSocket proxy = listener()) {
                ProviderProxySettings settings = new ProviderProxySettings();
                settings.setEnabled(true);
                settings.setHost("127.0.0.1");
                settings.setPort(proxy.getLocalPort());
                InetSocketAddress target = InetSocketAddress.createUnresolved("game.test", 25565);
                CompletableFuture<String> request = CompletableFuture.supplyAsync(() -> {
                    try (Socket peer = proxy.accept()) {
                        peer.setSoTimeout(3000);
                        BufferedReader reader = new BufferedReader(
                            new InputStreamReader(peer.getInputStream(), StandardCharsets.US_ASCII));
                        String first = reader.readLine();
                        while (!reader.readLine()
                            .isEmpty()) {}
                        String response = allowed ? "200 OK\r\n\r\nA" : "403 Forbidden\r\n\r\n";
                        peer.getOutputStream()
                            .write(("HTTP/1.1 " + response).getBytes(StandardCharsets.US_ASCII));
                        return first;
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                });
                if (allowed) {
                    try (Socket socket = GameplayProxy.open(target, settings, 3000)) {
                        Assert.assertEquals(
                            'A',
                            socket.getInputStream()
                                .read());
                    }
                } else {
                    Assert.assertThrows(IOException.class, () -> GameplayProxy.open(target, settings, 3000));
                }
                Assert.assertEquals("CONNECT game.test:25565 HTTP/1.1", request.get(5, TimeUnit.SECONDS));
            }
        }
    }

    @Test
    public void socksConnectCarriesTheResolvedGameEndpoint() throws Exception {
        try (ServerSocket proxy = listener()) {
            ProviderProxySettings settings = GameplayProxy.normalizeSettings(null);
            settings.setEnabled(true);
            settings.setHost("127.0.0.1");
            settings.setPort(proxy.getLocalPort());
            CompletableFuture<Integer> request = CompletableFuture.supplyAsync(() -> {
                try (Socket peer = proxy.accept()) {
                    peer.setSoTimeout(3000);
                    DataInputStream input = new DataInputStream(peer.getInputStream());
                    Assert.assertEquals(5, input.readUnsignedByte());
                    input.readFully(new byte[input.readUnsignedByte()]);
                    peer.getOutputStream()
                        .write(new byte[] { 5, 0 });
                    byte[] header = new byte[8];
                    input.readFully(header);
                    Assert.assertArrayEquals(new byte[] { 5, 1, 0, 1, 127, 0, 0, 1 }, header);
                    int port = input.readUnsignedShort();
                    peer.getOutputStream()
                        .write(new byte[] { 5, 0, 0, 1, 127, 0, 0, 1, 0, 1, 42 });
                    return port;
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            });
            try (Socket socket = GameplayProxy.open(new InetSocketAddress("127.0.0.1", 25565), settings, 3000)) {
                socket.setSoTimeout(3000);
                Assert.assertEquals(
                    42,
                    socket.getInputStream()
                        .read());
            }
            Assert.assertEquals(Integer.valueOf(25565), request.get(5, TimeUnit.SECONDS));
        }
    }

    private static ServerSocket listener() throws IOException {
        ServerSocket listener = new ServerSocket();
        listener.bind(new InetSocketAddress("127.0.0.1", 0));
        listener.setSoTimeout(3000);
        return listener;
    }
}
