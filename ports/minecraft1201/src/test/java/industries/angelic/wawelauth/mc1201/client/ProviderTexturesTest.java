package industries.angelic.wawelauth.mc1201.client;

import static org.junit.Assert.*;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import com.google.gson.JsonParser;
import com.mojang.authlib.minecraft.MinecraftProfileTexture.Type;
import com.mojang.authlib.properties.Property;
import industries.angelic.wawelauth.api.SkinImageUtil;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import org.junit.Test;

public class ProviderTexturesTest {
    @Test public void exportUsesOriginalCachedImageAndChecksItAtSaveTime() throws Exception {
        var path = java.nio.file.Files.createTempFile("wa-cache", ".png");
        try {
            var image = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
            javax.imageio.ImageIO.write(image, "PNG", path.toFile());
            byte[] original = java.nio.file.Files.readAllBytes(path);
            for (Type type : List.of(Type.SKIN, Type.CAPE)) {
                var source = ManagerPreview.cachedSource(path.toFile(), type);
                assertArrayEquals(original, source.read());
            }
            var source = ManagerPreview.cachedSource(path.toFile(), Type.SKIN);
            java.nio.file.Files.writeString(path, "invalid");
            assertThrows(java.io.IOException.class, source::read);
        } finally {
            java.nio.file.Files.deleteIfExists(path);
        }
        assertNull(ManagerPreview.cachedSource(path.toFile(), Type.SKIN));
        assertNull(ManagerPreview.cachedSource(null, Type.SKIN));
    }

    private static final UUID ID = UUID.randomUUID();
    private static final String ROOT = "https://accounts.example.org/api";
    private static final String SKIN = "https://textures.example.org/skin.png";

    private static ProviderTextures authority(String root, KeyPair pair) throws Exception {
        var metadata = JsonParser.parseString("""
            {"skinDomains":["textures.example.org",".cdn.example.org","127.0.0.1"]}
            """).getAsJsonObject();
        metadata.addProperty("signaturePublickey", Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()));
        return new ProviderTextures(new TrustedProvider("Fixture", root), metadata);
    }

    private static Property textures(KeyPair pair, String url) throws Exception {
        String json = """
            {"profileId":"%s","profileName":"Alpha","textures":{
              "SKIN":{"url":"%s","metadata":{"model":"slim"}},
              "CAPE":{"url":"https://edge.cdn.example.org/cape.png"}}}
            """.formatted(ID.toString().replace("-", ""), url);
        var value = Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
        var signer = Signature.getInstance("SHA1withRSA"); // authlib 4.0.43 texture property format
        signer.initSign(pair.getPrivate());
        signer.update(value.getBytes(StandardCharsets.UTF_8));
        return new Property("textures", value, Base64.getEncoder().encodeToString(signer.sign()));
    }

    @Test
    public void signedSkinAndCapeBelongToOneIssuerAndOneProfile() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        var pair = generator.generateKeyPair();
        var authority = authority(ROOT, pair);
        var property = textures(pair, SKIN);
        var assets = authority.verify(ID, "Alpha", property);
        assertEquals(List.of(Type.SKIN, Type.CAPE), assets.stream().map(ProviderTextures.Asset::type).toList());
        assertTrue(assets.get(0).slim());
        assertFalse(assets.get(1).slim());
        assertTrue(authority.verify(UUID.randomUUID(), "Alpha", property).isEmpty());
        assertTrue(authority.verify(ID, "Beta", property).isEmpty());
        assertTrue(authority.verify(ID, "Alpha", new Property("textures", property.getValue())).isEmpty());
        assertTrue(authority.verify(ID, "Alpha", new Property("textures", property.getValue(), "!")).isEmpty());
        assertTrue(authority.verify(ID, "Alpha", new Property("textures", property.getValue() + "A", property.getSignature())).isEmpty());
        assertTrue(authority(ROOT, generator.generateKeyPair()).verify(ID, "Alpha", property).isEmpty());
        assertNotEquals(assets, authority("https://other.example.org", pair).verify(ID, "Alpha", property));
    }

    @Test
    public void legacySkinUrlUsesOnlyHttpsOnTheSignedHost() throws Exception {
        var pair = KeyPairGenerator.getInstance("RSA").generateKeyPair();
        var authority = authority(ROOT, pair);
        var property = textures(pair, "http://textures.example.org/skin%20file.png?v=1");
        var assets = authority.verify(ID, "Alpha", property);
        assertEquals("https://textures.example.org/skin%20file.png?v=1", assets.get(0).uri().toString());
        assertEquals(2, authority.verify(ID, "Alpha", property).size());
    }

    @Test
    public void restrictSourcesToDeclaredDomainsAndFixtureOrigin() throws Exception {
        var pair = KeyPairGenerator.getInstance("RSA").generateKeyPair();
        var authority = authority(ROOT, pair);
        for (var url : List.of("http://textures.example.org:80/skin", "https://other.example.org/skin",
                "http://other.example.org/skin", "http://user@textures.example.org/skin",
                "https://notcdn.example.org/skin", "https://textures.example.org:8080/skin")) {
            var assets = authority.verify(ID, "Alpha", textures(pair, url));
            assertEquals(1, assets.size());
            assertEquals(Type.CAPE, assets.get(0).type());
        }
        var fixture = authority("http://127.0.0.1:7210/test", pair);
        assertTrue(fixture.verify(ID, "Alpha", textures(pair, "http://127.0.0.1:7211/skin")).isEmpty());
        assertEquals(1, fixture.verify(ID, "Alpha", textures(pair, "http://127.0.0.1:7210/skin")).size());
    }

    @Test
    public void hdSkinsKeepLayersAndMirrorLegacyLimbsAtFullResolution() {
        var square = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        square.setRGB(75, 4, 0x80334455);
        int[] skin = SkinImageUtil.skinPixels(square, true);
        assertEquals(0x80334455, skin[4 * 128 + 75]);
        assertEquals(0xff000000, skin[100 * 128 + 35]);
        assertEquals(0, skin[100 * 128 + 15]);

        var old = new BufferedImage(128, 64, BufferedImage.TYPE_INT_RGB);
        old.setRGB(88, 40, 0xff123456);
        skin = SkinImageUtil.skinPixels(old, true);
        assertEquals(128 * 128, skin.length);
        assertEquals(0xff123456, skin[104 * 128 + 79]);
        assertEquals(0, skin[75]);
    }

    @Test
    public void inspectDimensionsBeforeNativeDecode() {
        var header = ByteBuffer.allocate(33).putLong(0x89504e470d0a1a0aL).putInt(13).putInt(0x49484452)
            .putInt(64).putInt(32);
        assertTrue(ProviderTextures.validPngHeader(header.array(), Type.SKIN));
        assertTrue(ProviderTextures.validPngHeader(header.array(), Type.CAPE));
        header.putInt(20, 64);
        assertTrue(ProviderTextures.validPngHeader(header.array(), Type.SKIN));
        assertFalse(ProviderTextures.validPngHeader(header.array(), Type.CAPE));
        header.putInt(16, 128).putInt(20, 128);
        assertTrue(ProviderTextures.validPngHeader(header.array(), Type.SKIN));
        header.putInt(20, 64);
        assertTrue(ProviderTextures.validPngHeader(header.array(), Type.SKIN));
        header.putInt(16, 96).putInt(20, 96);
        assertFalse(ProviderTextures.validPngHeader(header.array(), Type.SKIN));
        header.putInt(16, 1280).putInt(20, 640);
        assertFalse(ProviderTextures.validPngHeader(header.array(), Type.SKIN));
        assertTrue(ProviderTextures.validPngHeader(header.array(), Type.CAPE));
        header.putInt(16, 1282).putInt(20, 641);
        assertFalse(ProviderTextures.validPngHeader(header.array(), Type.CAPE));
        header.putInt(20, Integer.MAX_VALUE);
        assertFalse(ProviderTextures.validPngHeader(header.array(), Type.SKIN));
        assertFalse(ProviderTextures.validPngHeader(new byte[0], Type.SKIN));
    }
}
