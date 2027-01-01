package industries.angelic.wawelauth.forge1201.client;

import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.minecraft.MinecraftProfileTexture.Type;
import com.mojang.authlib.properties.Property;
import industries.angelic.wawelauth.wawelcore.image.GifUtil;
import industries.angelic.wawelauth.wawelcore.crypto.PropertyVerifier;
import industries.angelic.wawelauth.wawelcore.util.Base64Decoding;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import industries.angelic.wawelauth.wawelclient.http.ProviderRoutedHttp;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;

/** Client-owned provider metadata and verified cosmetics. Never use a ping or player property as an API root. */
final class ProviderTextures {
    private record Authority(String name, String root, String fingerprint) {}
    private static final Cache<Authority, ProviderTextures> authorities = CacheBuilder.newBuilder()
        .maximumSize(32).expireAfterWrite(10, TimeUnit.MINUTES).build();
    private static final Cache<Asset, byte[]> images = CacheBuilder.newBuilder()
        .maximumWeight(8 * 1024 * 1024).weigher((Asset asset, byte[] bytes) -> bytes.length)
        .expireAfterWrite(2, TimeUnit.MINUTES).build();

    static void invalidate() { images.invalidateAll(); }

    record Asset(String issuer, String providerName, Type type, URI uri, boolean slim) {
        byte[] pixels() throws Exception {
            return images.get(this, () -> {
                byte[] data = fetch(providerName, issuer, uri, 1024 * 1024);
                if (!validImage(data, type)) throw new IOException("Invalid player texture");
                return data;
            });
        }
    }

    private final URI root;
    private final String providerName;
    private final PublicKey key;
    private final List<String> domains;

    ProviderTextures(TrustedProvider provider, JsonObject metadata) throws GeneralSecurityException {
        root = URI.create(provider.apiRoot());
        providerName = provider.name();
        key = provider.signatureKey(metadata.get("signaturePublickey").getAsString());
        domains = new ArrayList<>();
        for (var entry : metadata.getAsJsonArray("skinDomains")) {
            String host = entry.getAsString().toLowerCase(Locale.ROOT);
            if (!host.isBlank() && !host.equals(".")) domains.add(host);
        }
    }

    static boolean accepts(String issuer, UUID id, String name, Property replacement) {
        try {
            var authority = authority(issuer);
            return authority != null && authority.verifiedPayload(id, name, replacement) != null;
        } catch (Exception failure) {
            return false;
        }
    }

    private static ProviderTextures authority(String issuer) throws Exception {
        for (var provider : ClientAccounts.providers()) {
            if (!provider.issuer().equals(issuer)) continue;
            var key = new Authority(provider.name(), provider.apiRoot(), provider.localFingerprint());
            return authorities.get(key, () -> new ProviderTextures(provider,
                json(fetch(key.name(), key.root(), URI.create(key.root() + "/"), 128 * 1024))));
        }
        return null;
    }

    static List<Asset> resolve(String issuer, UUID id, String name, Property property) throws Exception {
        if (!property.hasSignature()) return List.of();
        var authority = authority(issuer);
        return authority == null ? List.of() : authority.verify(id, name, property);
    }

    private JsonObject verifiedPayload(UUID id, String name, Property property) {
        if (!PropertyVerifier.verify(property.getValue(), property.getSignature(), key)) return null;
        var payload = json(Base64Decoding.decode(property.getValue()));
        String profileId = payload.get("profileId").getAsString();
        if (!(id.toString().equalsIgnoreCase(profileId) || id.toString().replace("-", "").equalsIgnoreCase(profileId))
            || !name.equals(payload.get("profileName").getAsString())) return null;
        return payload.getAsJsonObject("textures");
    }

    List<Asset> verify(UUID id, String name, Property property) {
        var textures = verifiedPayload(id, name, property);
        if (textures == null) return List.of();
        var assets = new ArrayList<Asset>();
        for (Type type : List.of(Type.SKIN, Type.CAPE)) {
            if (!textures.has(type.name())) continue;
            var entry = textures.getAsJsonObject(type.name());
            URI uri = URI.create(entry.get("url").getAsString());
            // Some signed payloads (including Ely.by) still spell the asset URL with http.
            // Change only the transport after signature verification. Never retry in cleartext.
            if ("https".equals(root.getScheme()) && "http".equalsIgnoreCase(uri.getScheme()) && uri.getPort() == -1) {
                uri = URI.create("https" + uri.toString().substring(4));
            }
            if (!allowed(uri)) continue;
            var metadata = entry.getAsJsonObject("metadata");
            boolean slim = type == Type.SKIN && metadata != null && metadata.has("model")
                && "slim".equals(metadata.get("model").getAsString());
            assets.add(new Asset(root.toString(), providerName, type, uri, slim));
        }
        return assets;
    }

    private boolean allowed(URI uri) {
        if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawFragment() != null) return false;
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (domains.stream().noneMatch(d -> d.startsWith(".") ? host.endsWith(d) : host.equals(d))) return false;
        if ("http".equals(root.getScheme())) {
            // Only a loopback fixture may use HTTP, and only at its configured origin.
            return root.getScheme().equals(uri.getScheme()) && root.getRawAuthority().equals(uri.getRawAuthority());
        }
        return "https".equalsIgnoreCase(uri.getScheme()) && (uri.getPort() == -1 || uri.getPort() == 443
            || (host.equals(root.getHost()) && uri.getPort() == root.getPort()));
    }

    static boolean validImage(byte[] data, Type type) {
        if (type == Type.CAPE && data.length >= 10
            && GifUtil.isGif(data)) {
            var header = ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            int width = Short.toUnsignedInt(header.getShort(6)), height = Short.toUnsignedInt(header.getShort(8));
            return width >= 64 && width <= 1280 && width == 2 * height;
        }
        return validPngHeader(data, type);
    }

    static boolean validPngHeader(byte[] data, Type type) {
        if (data.length < 33) return false;
        var header = ByteBuffer.wrap(data);
        if (header.getLong() != 0x89504e470d0a1a0aL || header.getInt() != 13 || header.getInt() != 0x49484452) return false;
        int width = header.getInt(), height = header.getInt();
        if (type == Type.SKIN) return width >= 64 && width <= 1024 && width % 64 == 0
            && (height == width / 2 || height == width);
        return type == Type.CAPE && width >= 64 && width <= 1280 && width == 2 * height && height > 0;
    }

    private static JsonObject json(byte[] bytes) {
        return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static byte[] fetch(String name, String root, URI uri, int limit) throws IOException {
        var registry = ClientAccounts.store().registry;
        var current = registry.applyRuntimeOverrides(registry.getProvider(name));
        if (current == null || !root.equals(ProviderEndpoint.key(
            current.getApiRoot() == null ? current.getAuthServerUrl() : current.getApiRoot())))
            throw new IOException("Texture provider changed");
        try (var routed = ProviderRoutedHttp.openConnection(uri.toString(), current, 4000, 5000, "WawelAuth", "Texture")) {
            var connection = routed.getConnection();
            connection.setInstanceFollowRedirects(false);
            if (connection.getResponseCode() != 200 || connection.getContentLengthLong() > limit)
                throw new IOException("Provider response unavailable");
            try (var input = connection.getInputStream()) {
                var bytes = input.readNBytes(limit + 1);
                if (bytes.length > limit) throw new IOException("Provider response too large");
                return bytes;
            }
        }
    }
}
