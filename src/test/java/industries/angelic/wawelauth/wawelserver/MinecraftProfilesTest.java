package industries.angelic.wawelauth.wawelserver;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.Assert;
import org.junit.Test;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;

import industries.angelic.wawelauth.wawelcore.session.SessionVerifier;

public class MinecraftProfilesTest {

    @Test
    public void onlyLegacyConversionDropsUnsignedProperties() {
        UUID id = UUID.randomUUID();
        Map<String, Object> response = new HashMap<>();
        response.put("id", id.toString());
        response.put("name", "Jack");
        Map<String, String> texture = new HashMap<>();
        texture.put("name", "textures");
        texture.put("value", "original");
        texture.put("signature", "signed");
        Map<String, String> extra = new HashMap<>(texture);
        extra.put("name", "extra");
        extra.put("signature", " ");
        response.put("properties", Arrays.asList(texture, extra));

        SessionVerifier.Verified hit = new SessionVerifier(Assert::fail)
            .verify("Jack", "hash", (name, hash) -> response, null, Collections.emptyList());
        GameProfile converted = MinecraftProfiles.toGameProfile(hit.profile);
        Assert.assertEquals(id, converted.getId());
        Assert.assertEquals("Jack", converted.getName());
        Assert.assertEquals(2, hit.profile.properties.size());
        Assert.assertEquals(
            1,
            converted.getProperties()
                .size());
        Property property = converted.getProperties()
            .get("textures")
            .iterator()
            .next();
        Assert.assertEquals("original", property.getValue());
        Assert.assertEquals("signed", property.getSignature());
    }
}
