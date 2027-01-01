package industries.angelic.wawelauth.wawelnet;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.wawelcore.config.ServerConfig;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.HttpServerCodec;

public class ProtocolSwitchHandlerTest {

    private final ServerConfig.Http config = new ServerConfig.Http();
    private final ProtocolSwitchHandler handler = new ProtocolSwitchHandler(
        config,
        false,
        () -> {},
        () -> new HttpRequestHandler(null));

    @Test
    public void fragmentedGameHandshakeReachesTheOriginalPipelineIntact() {
        EmbeddedChannel channel = new EmbeddedChannel(handler);
        Assert.assertFalse(channel.writeInbound(Unpooled.wrappedBuffer(new byte[] { 22 })));
        Assert.assertTrue(channel.writeInbound(Unpooled.wrappedBuffer(new byte[] { 0, 5 })));
        Assert.assertNull(
            channel.pipeline()
                .context(handler));
        ByteBuf data = (ByteBuf) channel.readInbound();
        try {
            Assert.assertEquals(3, data.readableBytes());
            Assert.assertEquals(22, data.readUnsignedByte());
            Assert.assertEquals(0, data.readUnsignedByte());
            Assert.assertEquals(5, data.readUnsignedByte());
        } finally {
            data.release();
            channel.finish();
        }
    }

    @Test
    public void httpsOnlyHostClosesPlainHttpBeforeDispatch() {
        EmbeddedChannel channel = new EmbeddedChannel(
            new ProtocolSwitchHandler(
                config,
                true,
                () -> Assert.fail("Unexpected connection handoff"),
                () -> new HttpRequestHandler(null)));
        channel.writeInbound(Unpooled.wrappedBuffer(new byte[] { 'P', 'O' }));
        Assert.assertFalse(channel.isOpen());
        Assert.assertNull(
            channel.pipeline()
                .get(HttpServerCodec.class));
        channel.finish();
    }

    @Test
    public void disabledTlsClosesWithoutInstallingHttp() {
        config.setHttpsEnabled(false);
        EmbeddedChannel channel = new EmbeddedChannel(handler);
        channel.writeInbound(Unpooled.wrappedBuffer(new byte[] { 22, 3 }));
        Assert.assertFalse(channel.isOpen());
        Assert.assertNull(
            channel.pipeline()
                .get(HttpServerCodec.class));
        channel.finish();
    }
}
