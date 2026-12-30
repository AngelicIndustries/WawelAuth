package industries.angelic.wawelauth.wawelcore.ping;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.UUID;

import org.junit.Assert;
import org.junit.Test;

import com.google.gson.JsonObject;

import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.config.ServerConfig;

public class ProviderPayloadTest {

    @Test
    public void legacyRosterAcceptsBothUuidFormsAndEmitsCompactKeys() {
        UUID player = UUID.fromString("01234567-89ab-cdef-0123-456789abcdef");
        String endpoint = "https://example.org/WA/sessionserver";
        String expected = "{\"players\":{\"0123456789abcdef0123456789abcdef\":\"" + endpoint + "\"}}";
        byte[] packet = PlayerProviderSyncPayload.encodeSingle(player, endpoint);
        Assert.assertEquals("WAUTH|PP", PlayerProviderSyncPayload.CHANNEL);
        Assert.assertEquals(expected, new String(packet, StandardCharsets.UTF_8));
        var roster = Collections.singletonMap(player, endpoint);
        Assert.assertEquals(roster, PlayerProviderSyncPayload.decode(packet));
        String mixed = "{\"players\":{\"bad\":\"ignored\",\"" + player + "\":\"" + endpoint + "\"}}";
        Assert.assertEquals(roster, PlayerProviderSyncPayload.decode(mixed.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void proxyCanAnnounceProvidersWithoutClaimingNameLookup() {
        ServerConfig config = new ServerConfig();
        config.setLocalAuthEnabled(false);
        FallbackServer provider = new FallbackServer();
        provider.setName(" Łódź ");
        provider.setSessionServerUrl(" https://example.org/WA/sessionserver/// ");
        provider.setSignaturePublicKeyBase64(" AQID ");
        config.setFallbackServers(Collections.singletonList(provider));
        JsonObject ping = WawelPingPayload.buildServerPayload(config);
        JsonObject descriptor = ping.getAsJsonArray("acceptedProviderDescriptors")
            .get(0)
            .getAsJsonObject();
        Assert.assertEquals(
            "Łódź",
            descriptor.get("name")
                .getAsString());
        Assert.assertEquals(
            "https://example.org/WA/authserver",
            descriptor.get("authServerUrl")
                .getAsString());
        Assert.assertEquals(
            "https://example.org/WA/sessionserver",
            descriptor.get("sessionServerUrl")
                .getAsString());
        Assert.assertEquals(
            "AQID",
            descriptor.get("signaturePublickey")
                .getAsString());
        Assert.assertNull(WawelPingPayload.normalizeUrl(" /// "));
        Assert.assertEquals("WAUTH|CAPS", WawelCapabilitySyncPayload.CHANNEL);
        Assert.assertFalse(ping.has("nameLookup"));
        Assert.assertEquals(
            ping,
            WawelCapabilitySyncPayload.decodePayload(WawelCapabilitySyncPayload.encode(config, null, false)));
        ping.addProperty("nameLookup", true);
        Assert.assertEquals(
            ping,
            WawelCapabilitySyncPayload.decodePayload(WawelCapabilitySyncPayload.encodeServerPayload(config, null)));
    }
}
