package industries.angelic.wawelauth.forge1201;

import java.security.GeneralSecurityException;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import industries.angelic.wawelauth.wawelcore.admission.AdmissionClient;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.Test;

import static org.junit.Assert.*;

public class VelocityBackendTest {
    private final SecretKeySpec key = new SecretKeySpec(new byte[32], "HmacSHA256");
    private final UUID attempt = UUID.randomUUID();
    private final GameProfile player = new GameProfile(UUID.randomUUID(), "Alex_2");

    private VelocityBackend.Forwarded roundTrip(int version, boolean trailing, SecretKeySpec receiver)
        throws GeneralSecurityException {
        var frame = new FriendlyByteBuf(Unpooled.buffer());
        try {
            frame.writeZero(32);
            frame.writeVarInt(version);
            frame.writeUtf("2001:db8::1");
            frame.writeGameProfile(player);
            if (trailing) frame.writeByte(1);
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            mac.update(frame.nioBuffer(32, frame.writerIndex() - 32));
            frame.setBytes(0, mac.doFinal());
            return VelocityBackend.decode(frame, receiver);
        } finally {
            frame.release();
        }
    }

    @Test
    public void authenticatedProfileKeepsTheOriginalTextureButConsumesItsTransfer() throws Exception {
        var properties = player.getProperties();
        properties.put("textures", new Property("textures", "data", "signature"));
        properties.put(AdmissionClient.PROPERTY, new Property(AdmissionClient.PROPERTY, attempt.toString()));
        var decoded = roundTrip(1, false, key);
        assertEquals(attempt, decoded.attempt());
        assertEquals(player.getId(), decoded.profile().getId());
        assertEquals("Alex_2", decoded.profile().getName());
        assertEquals(16, decoded.address().getAddress().length);
        assertEquals(1, decoded.profile().getProperties().size());
        assertEquals("signature", decoded.profile().getProperties().get("textures").iterator().next().getSignature());
    }

    @Test
    public void requiresOneCompleteSupportedReplyAndTheConfiguredKey() throws Exception {
        assertNull(VelocityBackend.decode(null, key));
        assertNull(roundTrip(1, false, key));
        player.getProperties().put(AdmissionClient.PROPERTY, new Property(AdmissionClient.PROPERTY, attempt.toString()));
        assertNull(roundTrip(2, false, key));
        assertNull(roundTrip(1, true, key));
        assertNull(roundTrip(1, false, new SecretKeySpec(new byte[] {1}, "HmacSHA256")));
    }
}
