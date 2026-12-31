package industries.angelic.wawelauth.wawelclient.oauth;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import industries.angelic.wawelauth.wawelcore.data.UuidUtil;
import industries.angelic.wawelauth.wawelcore.util.Base64Decoding;
import industries.angelic.wawelauth.wawelcore.util.StringUtil;

/** OAuth device grants for the two registered public clients. No Minecraft or proxy dependencies. */
public class DeviceAuthorization {

    public enum Provider {

        ELY_BY("https://account.ely.by/api/authlib-injector", "wawel-auth", "account_info minecraft_server_session",
            "https://account.ely.by/api/oauth2/v1/devicecode", "https://account.ely.by/api/oauth2/v1/token"),
        LITTLE_SKIN("https://littleskin.cn/api/yggdrasil", "1383",
            "openid Yggdrasil.PlayerProfiles.Select Yggdrasil.MinecraftToken.Create",
            "https://open.littleskin.cn/oauth/device_code", "https://open.littleskin.cn/oauth/token");

        public final String apiRoot;
        private final String clientId;
        private final String scopes;
        private final String deviceUrl;
        private final String tokenUrl;

        Provider(String apiRoot, String clientId, String scopes, String deviceUrl, String tokenUrl) {
            this.apiRoot = apiRoot;
            this.clientId = clientId;
            this.scopes = scopes;
            this.deviceUrl = deviceUrl;
            this.tokenUrl = tokenUrl;
        }

        public static Provider forRoot(String root) {
            for (Provider provider : values()) {
                if (provider.apiRoot.equals(root)) return provider;
            }
            return null;
        }

        private URI browser(String url) throws IOException {
            URI uri = URI.create(url);
            String host = uri.getHost();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo() != null
                || (uri.getPort() != -1 && uri.getPort() != 443)
                || !(URI.create(deviceUrl)
                    .getHost()
                    .equalsIgnoreCase(host) || (this == ELY_BY && "ely.by".equalsIgnoreCase(host)))) {
                throw new IOException("Unexpected authorization page");
            }
            return uri;
        }
    }

    public interface Http {

        JsonObject request(String url, String mime, String body, String bearer) throws IOException;
    }

    public static final class Prompt {

        public final String userCode;
        public final URI page;
        private final Provider provider;
        private final String deviceCode;
        private final int interval;
        private final long expires;

        private Prompt(Provider provider, JsonObject response) throws IOException {
            this.provider = provider;
            deviceCode = required(response, "device_code");
            userCode = required(response, "user_code");
            if (userCode.length() > 64 || !userCode.matches("[ -~]+")) throw new IOException("Invalid user code");
            String complete = optional(response, "verification_uri_complete");
            page = provider.browser(complete == null ? required(response, "verification_uri") : complete);
            interval = response.has("interval") ? Math.max(
                1,
                response.get("interval")
                    .getAsInt())
                : 5;
            int lifetime = response.has("expires_in") ? response.get("expires_in")
                .getAsInt() : 300;
            expires = System.nanoTime() + TimeUnit.SECONDS.toNanos(Math.max(0, lifetime));
        }
    }

    protected final Provider service;

    public DeviceAuthorization(Provider service) {
        this.service = service;
    }

    public Prompt begin(Http http, boolean offlineAccess) throws IOException {
        String scope = service.scopes + (offlineAccess ? " offline_access" : "");
        return new Prompt(service, form(http, service.deviceUrl, "scope", scope));
    }

    public LoginResult await(Http http, Prompt prompt, BooleanSupplier cancelled) throws IOException {
        if (prompt.provider != service) throw new IllegalArgumentException("Wrong provider");
        long interval = prompt.interval;
        while (!cancelled.getAsBoolean()) {
            long remaining = prompt.expires - System.nanoTime();
            if (remaining <= 0) break;
            pause(Math.min(remaining, TimeUnit.SECONDS.toNanos(interval)));
            if (cancelled.getAsBoolean() || prompt.expires - System.nanoTime() <= 0) break;
            JsonObject tokens;
            try {
                tokens = form(
                    http,
                    service.tokenUrl,
                    "grant_type",
                    "urn:ietf:params:oauth:grant-type:device_code",
                    "device_code",
                    prompt.deviceCode);
            } catch (HttpStatusException e) {
                if ("slow_down".equals(e.error)) interval += 5;
                else if (!"authorization_pending".equals(e.error)) throw e;
                continue;
            }
            if (!cancelled.getAsBoolean()) return finish(http, tokens, null, null, null);
            break;
        }
        if (cancelled.getAsBoolean()) throw new IOException("Sign-in cancelled");
        throw new CodeExpiredException();
    }

    public static final class CodeExpiredException extends IOException {

        private CodeExpiredException() {
            super("Code expired. Try again.");
        }
    }

    void pause(long nanos) throws IOException {
        try {
            TimeUnit.NANOSECONDS.sleep(nanos);
        } catch (InterruptedException interrupted) {
            Thread.currentThread()
                .interrupt();
            throw new IOException("Sign-in cancelled");
        }
    }

    protected LoginResult renew(Http http, String refresh, UUID id, String name) throws IOException {
        JsonObject tokens = form(http, service.tokenUrl, "grant_type", "refresh_token", "refresh_token", refresh);
        return finish(http, tokens, refresh, id, name);
    }

    protected MinecraftProfile elyProfile(Http http, String token) throws IOException {
        if (service != Provider.ELY_BY) throw new IOException("Profile lookup unavailable");
        JsonObject profile = http.request("https://account.ely.by/api/account/v1/info", null, null, token);
        return new MinecraftProfile(required(profile, "username"), UuidUtil.fromUnsigned(required(profile, "uuid")));
    }

    private LoginResult finish(Http http, JsonObject tokens, String previousRefresh, UUID id, String name)
        throws IOException {
        String token = required(tokens, "access_token");
        String refresh = optional(tokens, "refresh_token");
        if (refresh == null) refresh = previousRefresh;
        if (service == Provider.ELY_BY) {
            MinecraftProfile profile = elyProfile(http, token);
            return new LoginResult(profile.getName(), profile.getUuid(), token, refresh, null);
        }

        // The selected profile is a hint from the token endpoint. LittleSkin authorizes the Minecraft
        // token separately for this UUID. Never substitute the first available character.
        if (id == null || name == null) {
            String[] parts = required(tokens, "id_token").split("\\.");
            if (parts.length < 2) throw new IOException("Missing selected profile");
            JsonObject selected = json(new String(Base64Decoding.decodeUrl(parts[1]), StandardCharsets.UTF_8))
                .getAsJsonObject("selectedProfile");
            UUID selectedId = UuidUtil.fromUnsigned(required(selected, "id"));
            if (id != null && !id.equals(selectedId)) throw new IOException("Profile changed");
            id = selectedId;
            name = optional(selected, "name");
        }
        JsonObject request = new JsonObject();
        request.addProperty("uuid", UuidUtil.toUnsigned(id));
        JsonObject result = http
            .request(service.apiRoot + "/authserver/oauth", "application/json", request.toString(), token);
        if (result.has("selectedProfile") && !result.get("selectedProfile")
            .isJsonNull()) {
            JsonObject selected = result.getAsJsonObject("selectedProfile");
            if (!id.equals(UuidUtil.fromUnsigned(required(selected, "id")))) throw new IOException("Profile changed");
            name = required(selected, "name");
        } else if (name == null && result.has("availableProfiles")
            && result.get("availableProfiles")
                .isJsonArray()) {
                    for (JsonElement entry : result.getAsJsonArray("availableProfiles")) {
                        if (!entry.isJsonObject()) continue;
                        JsonObject profile = entry.getAsJsonObject();
                        String candidate = optional(profile, "id");
                        if (candidate != null && id.equals(UuidUtil.fromUnsigned(candidate))) {
                            name = required(profile, "name");
                            break;
                        }
                    }
                }
        if (name == null) throw new IOException("Missing selected profile name");
        return new LoginResult(name, id, required(result, "accessToken"), refresh, optional(result, "clientToken"));
    }

    private JsonObject form(Http http, String url, String... fields) throws IOException {
        StringBuilder form = new StringBuilder("client_id=").append(service.clientId);
        for (int i = 0; i < fields.length; i += 2) {
            form.append('&')
                .append(fields[i])
                .append('=')
                .append(URLEncoder.encode(fields[i + 1], "UTF-8"));
        }
        return http.request(url, "application/x-www-form-urlencoded", form.toString(), null);
    }

    private static String optional(JsonObject obj, String field) {
        return obj == null || !obj.has(field)
            || obj.get(field)
                .isJsonNull() ? null
                    : StringUtil.trimToNull(
                        obj.get(field)
                            .getAsString());
    }

    private static String required(JsonObject obj, String field) throws IOException {
        String value = optional(obj, field);
        if (value == null) throw new IOException("Missing " + field);
        return value;
    }

    private static JsonObject json(String text) throws IOException {
        try {
            return new JsonParser().parse(text)
                .getAsJsonObject();
        } catch (RuntimeException invalid) {
            throw new IOException("Invalid provider response");
        }
    }

    public static JsonObject exchange(HttpURLConnection connection, String mime, String body, String bearer)
        throws IOException {
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            connection.setRequestProperty("Accept", "application/json");
            if (bearer != null) connection.setRequestProperty("Authorization", "Bearer " + bearer);
            if (body != null) {
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Content-Type", mime);
                connection.setDoOutput(true);
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            int status = connection.getResponseCode();
            boolean ok = status >= 200 && status < 300;
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream in = ok ? connection.getInputStream() : connection.getErrorStream()) {
                if (in != null) {
                    byte[] buffer = new byte[4096];
                    int count;
                    while ((count = in.read(buffer)) != -1) {
                        if (bytes.size() + count > 1024 * 1024) throw new IOException("Response too large");
                        bytes.write(buffer, 0, count);
                    }
                }
            }
            String text = bytes.toString("UTF-8");
            if (!ok) throw new HttpStatusException(status, text);
            return json(text);
        } finally {
            connection.disconnect();
        }
    }

    public static class HttpStatusException extends IOException {

        private final int statusCode;
        private final String error;

        public HttpStatusException(int statusCode, String body) {
            super("OAuth request failed (HTTP " + statusCode + ")");
            this.statusCode = statusCode;
            String code = null;
            try {
                code = optional(json(body), "error");
            } catch (IOException | RuntimeException ignored) {}
            this.error = code;
        }

        public int getStatusCode() {
            return statusCode;
        }

        public boolean denied() {
            return "access_denied".equals(error);
        }

        public boolean expired() {
            return "expired_token".equals(error);
        }
    }

    public static final class LoginResult {

        private final String profileName;
        private final UUID profileUuid;
        private final String accessToken;
        private final String refreshToken;
        private final String clientToken;

        public LoginResult(String profileName, UUID profileUuid, String accessToken, String refreshToken,
            String clientToken) {
            this.profileName = profileName;
            this.profileUuid = profileUuid;
            this.accessToken = accessToken;
            this.refreshToken = refreshToken;
            this.clientToken = clientToken;
        }

        public String getProfileName() {
            return profileName;
        }

        public UUID getProfileUuid() {
            return profileUuid;
        }

        public String getAccessToken() {
            return accessToken;
        }

        public String getRefreshToken() {
            return refreshToken;
        }

        public String getClientToken() {
            return clientToken;
        }
    }

    public static class MinecraftProfile {

        private final String name;
        private final UUID uuid;

        public MinecraftProfile(String name, UUID uuid) {
            this.name = name;
            this.uuid = uuid;
        }

        public String getName() {
            return name;
        }

        public UUID getUuid() {
            return uuid;
        }
    }

}
