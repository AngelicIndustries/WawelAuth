package industries.angelic.wawelauth.forge1201.client;

import java.net.InetAddress;
import java.net.InetSocketAddress;

import industries.angelic.wawelauth.wawelclient.GameplayProxy;
import industries.angelic.wawelauth.wawelclient.GameplayProxyChannel;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxySettings;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxyType;
import io.netty.bootstrap.Bootstrap;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelOption;
import io.netty.channel.oio.OioEventLoopGroup;
import io.netty.util.concurrent.DefaultThreadFactory;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.nbt.CompoundTag;

/** Independent of account selection. Never reuse a saved route for a different address. */
public final class ServerProxy {
    public interface Entry {
        ServerProxy wawelauth$route();
        void wawelauth$route(ServerProxy route);
    }

    public interface Join {
        ProviderProxySettings wawelauth$proxy();
    }

    private static final String KEY = "wawelServerProxy";
    private final String address;
    private final ProviderProxySettings settings;

    ServerProxy(String address, ProviderProxySettings settings) {
        this.address = address;
        this.settings = GameplayProxy.normalizeSettings(settings);
    }

    public static ProviderProxySettings settings(ServerData server) {
        if (server == null || server.isLan()) return null;
        var route = ((Entry) server).wawelauth$route();
        return route == null ? null : route.forAddress(server.ip);
    }

    ProviderProxySettings forAddress(String current) {
        return address.equals(current) ? GameplayProxy.normalizeSettings(settings) : null;
    }

    public void write(CompoundTag tag, String current) {
        if (!address.equals(current)) return;
        var value = new CompoundTag();
        value.putString("address", address);
        value.putBoolean("enabled", settings.isEnabled());
        value.putString("type", settings.getType().name());
        if (settings.getHost() != null) value.putString("host", settings.getHost());
        if (settings.getPort() != null) value.putInt("port", settings.getPort());
        if (settings.getUsername() != null) value.putString("username", settings.getUsername());
        if (settings.getPassword() != null) value.putString("password", settings.getPassword());
        tag.put(KEY, value);
    }

    public static ServerProxy read(CompoundTag tag) {
        if (!tag.contains(KEY)) return null;
        var value = tag.getCompound(KEY);
        var settings = new ProviderProxySettings();
        settings.setEnabled(value.getBoolean("enabled"));
        settings.setType("HTTP".equals(value.getString("type")) ? ProviderProxyType.HTTP : ProviderProxyType.SOCKS);
        settings.setHost(value.getString("host"));
        if (value.contains("port")) settings.setPort(value.getInt("port"));
        settings.setUsername(value.getString("username"));
        settings.setPassword(value.getString("password"));
        return new ServerProxy(value.getString("address"), settings);
    }

    private static final class Workers {
        static final OioEventLoopGroup GROUP = new OioEventLoopGroup(0, new DefaultThreadFactory("WA Game Proxy", true));
    }

    public static ChannelFuture connect(Bootstrap vanilla, InetAddress address, int port) {
        var settings = Thread.currentThread() instanceof Join join ? join.wawelauth$proxy() : null;
        if (settings == null || !settings.isEnabled()) return vanilla.connect(address, port);
        GameplayProxy.validateSettings(settings);
        // Retain Forge's activation handler, codecs and login pipeline. Only replace the socket transport.
        var target = new InetSocketAddress(address, port);
        return new Bootstrap().group(Workers.GROUP).handler(vanilla.config().handler())
            .channelFactory(() -> new GameplayProxyChannel(settings, target))
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, GameplayProxy.CONNECT_TIMEOUT_MS)
            .connect(target);
    }
}
