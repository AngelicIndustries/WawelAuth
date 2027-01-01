package industries.angelic.wawelauth.wawelserver;

import java.nio.charset.StandardCharsets;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.util.Base64Decoding;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;

/** Web avatars use the verified provider's allowed skin domains and bounded texture fetcher. */
public final class ProfileSkins {

    private static final int MAX_HTTP_BYTES = 4_194_304;
    private static final int HTTP_CONNECT_TIMEOUT_MS = 10_000;
    private static final int HTTP_READ_TIMEOUT_MS = 10_000;

    private ProfileSkins() {}

    public static byte[] fallback(List<FallbackServer> providers, String issuer, String textures) {
        if (issuer == null || textures == null) return null;
        for (FallbackServer provider : providers) {
            if (provider == null || !provider.isEnabled()
                || !issuer.equals(ProviderEndpoint.configuredKey(provider.getSessionServerUrl()))) continue;
            String skin = extractSkinUrlFromTextureProperty(textures);
            return skin == null ? null : fetchFallbackSkinBytes(provider, skin);
        }
        return null;
    }

    static byte[] fetchFallbackSkinBytes(FallbackServer fallback, String skinUrl) {
        try {
            FallbackTextureHttp.Response response = FallbackTextureHttp.fetch(
                fallback,
                skinUrl,
                MAX_HTTP_BYTES,
                FallbackTextureHttp.DEFAULT_MAX_REDIRECTS,
                HTTP_CONNECT_TIMEOUT_MS,
                HTTP_READ_TIMEOUT_MS,
                "*/*");
            return response.status == 200 ? response.data : null;
        } catch (Exception e) {
            return null;
        }
    }

    static String parseSkinUrlFromProfileResponse(JsonObject profile) {
        if (profile == null) return null;
        JsonArray properties;
        try {
            properties = profile.getAsJsonArray("properties");
        } catch (Exception e) {
            return null;
        }
        if (properties == null) return null;

        for (JsonElement element : properties) {
            if (element == null || !element.isJsonObject()) continue;
            JsonObject prop = element.getAsJsonObject();
            String name = safeString(prop, "name");
            if (!"textures".equals(name)) continue;
            String value = safeString(prop, "value");
            if (value == null) continue;
            String skin = extractSkinUrlFromTextureProperty(value);
            if (skin != null) {
                return skin;
            }
        }
        return null;
    }

    private static String extractSkinUrlFromTextureProperty(String texturesBase64) {
        try {
            byte[] jsonBytes = Base64Decoding.decode(texturesBase64);
            JsonObject root = new JsonParser().parse(new String(jsonBytes, StandardCharsets.UTF_8))
                .getAsJsonObject();
            JsonObject textures = root.getAsJsonObject("textures");
            if (textures == null) return null;
            JsonObject skin = textures.getAsJsonObject("SKIN");
            if (skin == null) return null;
            return safeString(skin, "url");
        } catch (Exception e) {
            return null;
        }
    }

    private static String safeString(JsonObject object, String key) {
        if (object == null || key == null
            || !object.has(key)
            || object.get(key)
                .isJsonNull()) {
            return null;
        }
        try {
            return object.get(key)
                .getAsString();
        } catch (Exception e) {
            return null;
        }
    }

}
