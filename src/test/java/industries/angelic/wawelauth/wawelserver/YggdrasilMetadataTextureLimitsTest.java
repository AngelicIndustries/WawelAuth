package industries.angelic.wawelauth.wawelserver;

import org.junit.Assert;
import org.junit.Test;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import industries.angelic.wawelauth.wawelcore.config.RegistrationPolicy;
import industries.angelic.wawelauth.wawelcore.config.ServerConfig;
import industries.angelic.wawelauth.wawelcore.ping.WawelPingPayload;

public class YggdrasilMetadataTextureLimitsTest {

    private static final String PUBLIC_KEY = "AQID";

    private static JsonObject metadata(ServerConfig config) {
        return new Gson().toJsonTree(YggdrasilRoutes.buildMetadata(config, PUBLIC_KEY, "test"))
            .getAsJsonObject()
            .getAsJsonObject("meta")
            .getAsJsonObject("wawelauth");
    }

    @Test
    public void pingAndHttpAdvertiseTheSameAccountActions() {
        ServerConfig config = new ServerConfig();
        config.setPublicBaseUrl("https://example.org");
        for (RegistrationPolicy policy : RegistrationPolicy.values()) {
            config.getRegistration()
                .setPolicy(policy);
            JsonObject actions = metadata(config).getAsJsonObject("accountActions");
            Assert.assertEquals(
                1,
                actions.get("version")
                    .getAsInt());
            Assert.assertEquals(
                policy.name(),
                actions.get("registration")
                    .getAsString());
            Assert.assertTrue(
                actions.get("changePassword")
                    .getAsBoolean());
            Assert.assertTrue(
                actions.get("deleteAccount")
                    .getAsBoolean());
            Assert.assertEquals(
                actions,
                WawelPingPayload.buildServerPayload(config, PUBLIC_KEY)
                    .get("accountActions"));
        }
        config.setLocalAuthEnabled(false);
        Assert.assertFalse(
            WawelPingPayload.buildServerPayload(config, PUBLIC_KEY)
                .has("accountActions"));
    }

    @Test
    public void metadataTellsWhatTextureUploadsTake() {
        ServerConfig config = new ServerConfig();
        config.getTextures()
            .setMaxCapeWidth(256);
        config.getTextures()
            .setMaxCapeHeight(128);

        JsonObject textures = metadata(config).getAsJsonObject("textures");
        Assert.assertEquals(
            256,
            textures.get("maxCapeWidth")
                .getAsInt());
        Assert.assertEquals(
            128,
            textures.get("maxCapeHeight")
                .getAsInt());
        Assert.assertTrue(
            textures.get("allowAnimatedCapes")
                .getAsBoolean());
        Assert.assertEquals(
            256,
            textures.get("maxCapeFrameCount")
                .getAsInt());
        Assert.assertEquals(
            10_485_760,
            textures.get("maxAnimatedCapeFileSizeBytes")
                .getAsInt());
    }
}
