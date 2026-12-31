// Adapted from AngelLib ProtocolSwitchHandler (2157406, LGPL-3.0).
package industries.angelic.wawelauth.wawelnet;

import java.util.List;
import java.util.concurrent.TimeUnit;

import net.minecraft.network.NetworkManager;

import industries.angelic.wawelauth.wawelcore.config.ServerConfig;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPipeline;
import io.netty.handler.codec.ByteToMessageDecoder;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.ssl.SslHandler;
import io.netty.handler.timeout.ReadTimeoutHandler;

/** First handler on the standalone game port. Peeking leaves the original bytes for the selected pipeline. */
public final class ProtocolSwitchHandler extends ByteToMessageDecoder {

    static final String TIMEOUT_HANDLER_NAME = "http_timeout";
    static final String SSL_HANDLER_NAME = "https_ssl";

    private final List<?> networkManagers;
    private final ServerConfig.Http http;

    public ProtocolSwitchHandler(List<?> networkManagers, ServerConfig.Http http) {
        this.networkManagers = networkManagers;
        this.http = http;
    }

    @Override
    protected void decode(ChannelHandlerContext ctx, ByteBuf in, List<Object> out) {
        if (in.readableBytes() < 2) return;
        int first = in.getUnsignedByte(in.readerIndex());
        int second = in.getUnsignedByte(in.readerIndex() + 1);
        boolean tls = first == 0x16 && second == 0x03;
        if (tls && !http.isHttpsEnabled()) {
            ctx.close();
        } else if (tls || isHttp(first, second)) {
            switchToHttp(ctx, tls);
        } else {
            ctx.pipeline()
                .remove(this);
        }
    }

    private static boolean isHttp(int b1, int b2) {
        return (b1 == 'G' && b2 == 'E') // GET
            || (b1 == 'P' && b2 == 'O') // POST
            || (b1 == 'P' && b2 == 'U') // PUT
            || (b1 == 'D' && b2 == 'E') // DELETE
            || (b1 == 'H' && b2 == 'E') // HEAD
            || (b1 == 'O' && b2 == 'P') // OPTIONS
            || (b1 == 'P' && b2 == 'A'); // PATCH
    }

    private void switchToHttp(ChannelHandlerContext ctx, boolean https) {
        ChannelPipeline pipeline = ctx.pipeline();
        NetworkManager manager = pipeline.get(NetworkManager.class);
        if (manager != null) {
            // No game packets will arrive on this connection. Retire it from NetworkSystem.networkTick.
            synchronized (networkManagers) {
                networkManagers.remove(manager);
            }
        }
        for (String name : pipeline.names()) {
            if (pipeline.get(name) != null && pipeline.get(name) != this) pipeline.remove(name);
        }

        pipeline.addLast(TIMEOUT_HANDLER_NAME, new ReadTimeoutHandler(http.getReadTimeoutSeconds()));
        if (https) {
            SslHandler sslHandler = new SslHandler(HttpsContextProvider.newServerEngine());
            sslHandler.setHandshakeTimeout(http.getTlsHandshakeTimeoutSeconds(), TimeUnit.SECONDS);
            pipeline.addLast(SSL_HANDLER_NAME, sslHandler);
        }
        pipeline.addLast("http_codec", new HttpServerCodec());
        pipeline.addLast("http_aggregator", new HttpObjectAggregator(http.getMaxContentLengthBytes()));
        pipeline.addLast("http_handler", new HttpRequestHandler());

        // Removing ourselves makes ByteToMessageDecoder.handlerRemoved() fire
        // the buffered bytes into the next handler.
        pipeline.remove(this);
    }
}
