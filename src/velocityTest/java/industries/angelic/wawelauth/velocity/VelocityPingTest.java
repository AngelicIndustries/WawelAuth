package industries.angelic.wawelauth.velocity;

import java.util.List;

import org.junit.Assert;
import org.junit.Test;

import com.google.gson.JsonParser;
import com.velocitypowered.proxy.protocol.packet.StatusResponsePacket;

import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.ping.WawelCapabilitySyncPayload;
import io.netty.channel.embedded.EmbeddedChannel;

public class VelocityPingTest {

    private static FallbackServer provider(String path) {
        var provider = new FallbackServer();
        provider.setSessionServerUrl("https://issuer.test/" + path + "/sessionserver");
        return provider;
    }

    private static VelocitySettings settings() {
        var disabled = provider("disabled");
        disabled.setEnabled(false);
        return new VelocitySettings("10.77.0.1", List.of(provider("A"), disabled, provider("b")), false, true);
    }

    private static StatusResponsePacket send(VelocityPing handler, StatusResponsePacket original) {
        var channel = new EmbeddedChannel(handler);
        try {
            channel.writeOutbound(original);
            StatusResponsePacket reply = channel.readOutbound();
            Assert.assertNull(channel.readOutbound());
            Assert.assertNull(
                channel.pipeline()
                    .context(handler));
            return reply;
        } finally {
            channel.finishAndReleaseAll();
        }
    }

    @Test
    public void advertisesThePostJoinProvidersWithoutReplacingOtherPingFields() {
        var settings = settings();
        var handler = new VelocityPing(settings);
        var original = new StatusResponsePacket("""
            {"version":{"protocol":5},"description":{"text":"& <castle>"},"players":{"online":2},
             "favicon":"data:image/png;base64,AA==","angellib":{"other":true}}
            """);
        var expected = WawelCapabilitySyncPayload
            .decodePayload(WawelCapabilitySyncPayload.encode(settings, null, false));
        var result = JsonParser.parseString(send(handler, original).getStatus())
            .getAsJsonObject();
        var providers = result.getAsJsonObject("angellib")
            .remove("wawelauth")
            .getAsJsonObject();
        Assert.assertEquals(JsonParser.parseString(original.getStatus()), result);
        Assert.assertEquals(expected, providers);
        Assert.assertFalse(
            providers.get("localAuthSupported")
                .getAsBoolean());
        Assert.assertFalse(providers.has("apiRoot"));
        Assert.assertFalse(providers.has("nameLookup"));
        Assert.assertFalse(
            providers.toString()
                .contains("10.77.0.1"));
        Assert.assertEquals(
            JsonParser.parseString("[\"https://issuer.test/A/authserver\",\"https://issuer.test/b/authserver\"]"),
            providers.get("acceptedAuthServerUrls"));
    }

    @Test
    public void preservesUnexpectedOrOversizedRepliesAndCanServeTheNextConnection() {
        var handler = new VelocityPing(settings());
        for (String status : List
            .of("{", "[]", "{\"angellib\":false}", "{\"description\":\"" + "é".repeat(16200) + "\"}")) {
            var packet = new StatusResponsePacket(status);
            Assert.assertSame(packet, send(handler, packet));
        }
        var normal = new StatusResponsePacket("{}");
        Assert.assertNotSame(normal, send(handler, normal));
    }
}
