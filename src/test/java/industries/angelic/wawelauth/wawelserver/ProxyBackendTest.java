package industries.angelic.wawelauth.wawelserver;

import java.util.UUID;

import org.junit.Assert;
import org.junit.Test;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;

import industries.angelic.wawelauth.wawelcore.admission.AdmissionClient;

public class ProxyBackendTest {

    private final UUID attempt = UUID.randomUUID();
    private final GameProfile player = new GameProfile(UUID.randomUUID(), "Jack_2");

    @Test
    public void partialConfigurationCannotSilentlyStartAnUnguardedServer() {
        Assert.assertFalse(ProxyBackend.configured(null, null, null));
        Assert.assertFalse(ProxyBackend.configured("false", null, null));
        Assert.assertTrue(ProxyBackend.configured("true", "admission", null));
        Assert.assertThrows(IllegalStateException.class, () -> ProxyBackend.configured(null, "admission", null));
        Assert.assertThrows(IllegalStateException.class, () -> ProxyBackend.configured("false", null, "10.2.0.1"));
        Assert.assertThrows(IllegalStateException.class, () -> ProxyBackend.configured("yes", null, null));
        Assert.assertThrows(IllegalStateException.class, () -> ProxyBackend.configured("true", " ", null));
    }

    private void property(String value) {
        player.getProperties()
            .put(AdmissionClient.PROPERTY, new Property(AdmissionClient.PROPERTY, value));
    }

    @Test
    public void stripsCorrelationBeforeAskingAndRetainsOriginalTexture() {
        property(attempt.toString());
        Property texture = new Property("textures", "original", "signature");
        player.getProperties()
            .put("textures", texture);
        Assert.assertEquals(attempt, ProxyBackend.takeAttempt(player));
        Assert.assertNull(ProxyBackend.takeAttempt(player));
        Assert.assertSame(
            texture,
            player.getProperties()
                .get("textures")
                .iterator()
                .next());
    }

    @Test
    public void malformedMissingOrAmbiguousTransferNeverReachesAuthority() {
        Assert.assertNull(ProxyBackend.takeAttempt(player));
        property("invalid");
        Assert.assertNull(ProxyBackend.takeAttempt(player));
        property(attempt.toString());
        property(
            UUID.randomUUID()
                .toString());
        Assert.assertNull(ProxyBackend.takeAttempt(player));
        Assert.assertTrue(
            player.getProperties()
                .isEmpty());
    }
}
