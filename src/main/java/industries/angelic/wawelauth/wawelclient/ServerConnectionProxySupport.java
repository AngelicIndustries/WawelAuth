package industries.angelic.wawelauth.wawelclient;

import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.SocketAddress;

import net.minecraft.network.NetworkManager;
import net.minecraft.util.MessageDeserializer;
import net.minecraft.util.MessageDeserializer2;
import net.minecraft.util.MessageSerializer;
import net.minecraft.util.MessageSerializer2;

import com.google.common.util.concurrent.ThreadFactoryBuilder;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxySettings;
import industries.angelic.wawelauth.wawelclient.http.ProviderProxySupport;
import industries.angelic.wawelauth.wawelcore.config.ClientConfig;
import io.netty.bootstrap.Bootstrap;
import io.netty.bootstrap.ChannelFactory;
import io.netty.channel.Channel;
import io.netty.channel.ChannelException;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.oio.OioEventLoopGroup;
import io.netty.handler.timeout.ReadTimeoutHandler;

@SideOnly(Side.CLIENT)
public final class ServerConnectionProxySupport {

    private static final OioEventLoopGroup PROXY_EVENT_LOOPS = new OioEventLoopGroup(
        0,
        new ThreadFactoryBuilder().setNameFormat("Netty Proxy Client IO #%d")
            .setDaemon(true)
            .build());

    private ServerConnectionProxySupport() {}

    public static NetworkManager createProxiedLanClient(String host, int port, ProviderProxySettings settings) {
        final ProviderProxySettings normalized = GameplayProxy.normalizeSettings(settings);
        GameplayProxy.validateSettings(normalized);
        WawelAuth.debug(
            "Connecting to game server " + host
                + ":"
                + port
                + " via gameplay proxy "
                + ProviderProxySupport.describeProxySettings(normalized));

        final NetworkManager networkmanager = new NetworkManager(true);
        Bootstrap bootstrap = new Bootstrap();
        bootstrap.group(PROXY_EVENT_LOOPS)
            .channelFactory(new ChannelFactory<Channel>() {

                @Override
                public Channel newChannel() {
                    return new GameplayProxyChannel(normalized, InetSocketAddress.createUnresolved(host, port));
                }
            })
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, Integer.valueOf(GameplayProxy.CONNECT_TIMEOUT_MS))
            .handler(new ChannelInitializer() {

                @Override
                protected void initChannel(Channel channel) {
                    try {
                        channel.config()
                            .setOption(ChannelOption.IP_TOS, Integer.valueOf(24));
                    } catch (ChannelException ignored) {}

                    try {
                        channel.config()
                            .setOption(ChannelOption.TCP_NODELAY, Boolean.valueOf(false));
                    } catch (ChannelException ignored) {}

                    channel.pipeline()
                        .addLast("timeout", new ReadTimeoutHandler(20))
                        .addLast("splitter", new MessageDeserializer2())
                        .addLast("decoder", new MessageDeserializer(NetworkManager.field_152462_h))
                        .addLast("prepender", new MessageSerializer2())
                        .addLast("encoder", new MessageSerializer(NetworkManager.field_152462_h))
                        .addLast("packet_handler", networkmanager);
                }
            });

        if (isBlockedServer(host)) {
            throw new ChannelException(new ConnectException("Network is unreachable"));
        }
        bootstrap.connect(new ProxyTarget(host, port))
            .syncUninterruptibly();

        return networkmanager;
    }

    /**
     * Mojang's blocked-server check (patchy, which every 1.7.10 launcher loads as {@code com.mojang:netty}) replaces
     * Netty's connect and reads the IP of any {@link InetSocketAddress}, which an unresolved one doesn't have. The
     * proxy resolves the name, so its target reaches the channel as this instead, and the name is checked here when
     * the player turned the check on.
     */
    private static boolean isBlockedServer(String host) {
        if (!ClientConfig.enforceMojangBlockedServers) {
            return false;
        }
        try {
            Object blocked = Class.forName("com.mojang.patchy.BlockedServers")
                .getMethod("isBlockedServer", String.class)
                .invoke(null, host);
            return Boolean.TRUE.equals(blocked);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return false;
        }
    }

    /** A game server the proxy connects to by name. */
    private static final class ProxyTarget extends SocketAddress {

        private final String host;
        private final int port;

        private ProxyTarget(String host, int port) {
            this.host = host;
            this.port = port;
        }

        @Override
        public String toString() {
            return host + ":" + port;
        }
    }

}
