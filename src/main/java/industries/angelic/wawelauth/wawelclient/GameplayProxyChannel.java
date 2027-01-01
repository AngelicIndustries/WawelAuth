package industries.angelic.wawelauth.wawelclient;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketAddress;

import industries.angelic.wawelauth.wawelclient.data.ProviderProxySettings;
import io.netty.channel.socket.oio.OioSocketChannel;

/** Run the proxy handshake on the channel's own blocking IO worker before activating the game pipeline. */
public final class GameplayProxyChannel extends OioSocketChannel {

    private final Socket socket;
    private final ProviderProxySettings settings;
    private final InetSocketAddress target;

    public GameplayProxyChannel(ProviderProxySettings settings, InetSocketAddress target) {
        this(GameplayProxy.createGameplaySocket(settings), settings, target);
    }

    private GameplayProxyChannel(Socket socket, ProviderProxySettings settings, InetSocketAddress target) {
        super(socket);
        this.socket = socket;
        this.settings = settings;
        this.target = target;
    }

    @Override
    protected void doConnect(SocketAddress remote, SocketAddress local) throws Exception {
        boolean success = false;
        try {
            GameplayProxy.connect(socket, target, local, settings, config().getConnectTimeoutMillis());
            activate(socket.getInputStream(), socket.getOutputStream());
            success = true;
        } finally {
            if (!success) doClose();
        }
    }
}
