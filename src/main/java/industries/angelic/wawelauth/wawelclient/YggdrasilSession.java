package industries.angelic.wawelauth.wawelclient;

import java.io.IOException;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilHttpClient;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilRequestException;
import industries.angelic.wawelauth.wawelcore.data.UuidUtil;

/** Password login, profile binding and Yggdrasil session operations. */
final class YggdrasilSession extends AccountSession {

    private final YggdrasilHttpClient http;

    YggdrasilSession(YggdrasilHttpClient http) {
        this.http = http;
    }

    ClientAccount login(ClientProvider provider, String username, String password)
        throws IOException, YggdrasilRequestException {
        return finish(
            provider,
            username,
            begin(provider, username, password, UuidUtil.toUnsigned(UUID.randomUUID()), false));
    }

    JsonObject begin(ClientProvider provider, String username, String password, String client, boolean interactive)
        throws IOException, YggdrasilRequestException {
        JsonObject agent = new JsonObject();
        agent.addProperty("name", "Minecraft");
        agent.addProperty("version", 1);

        JsonObject body = new JsonObject();
        body.add("agent", agent);
        body.addProperty("username", username);
        body.addProperty("password", password);
        body.addProperty("clientToken", client);
        if (interactive && FactorClient.issuer(provider) != null) body.addProperty("wawelFactor", 1);
        body.addProperty("requestUser", true);

        return http.postJson(provider, provider.authUrl("/authenticate"), body);
    }

    ClientAccount finish(ClientProvider provider, String username, JsonObject response)
        throws IOException, YggdrasilRequestException {
        if (response == null || !response.has("accessToken") || response.has("challenge"))
            throw new IOException("Incomplete sign-in response.");
        ClientAccount account = new ClientAccount();
        account.setProviderName(provider.getName());
        applyResponse(account, response);

        JsonObject user = response.has("user") && !response.get("user")
            .isJsonNull() ? response.getAsJsonObject("user") : null;
        if (user != null && user.has("id")) {
            account.setUserUuid(
                user.get("id")
                    .getAsString());
        } else {
            // Preserve the existing local lookup key for providers that omit the user block.
            account.setUserUuid(
                UuidUtil.toUnsigned(UUID.nameUUIDFromBytes((provider.getName() + ":" + username).getBytes())));
        }
        if (user != null && user.has("properties")
            && user.get("properties")
                .isJsonArray()) {
            account.setUserPropertiesJson(
                user.getAsJsonArray("properties")
                    .toString());
        }

        if (account.getProfileUuid() == null && response.has("availableProfiles")
            && response.get("availableProfiles")
                .isJsonArray()) {
            JsonArray available = response.getAsJsonArray("availableProfiles");
            if (available.size() > 0) {
                // An available profile is not selected until the provider confirms the binding.
                applyProfile(
                    account,
                    available.get(0)
                        .getAsJsonObject());
                requestRefresh(provider, account, false);
            }
        }
        return account;
    }

    @Override
    void validate(ClientProvider provider, ClientAccount account) throws IOException, YggdrasilRequestException {
        http.postJson(provider, provider.authUrl("/validate"), sessionBody(account));
    }

    @Override
    String refreshUnavailableReason(ClientAccount account) {
        return account.ownsSession() ? null : "Session expired";
    }

    @Override
    void refresh(ClientProvider provider, ClientAccount account) throws IOException, YggdrasilRequestException {
        requestRefresh(provider, account, true);
    }

    private void requestRefresh(ClientProvider provider, ClientAccount account, boolean requestUser)
        throws IOException, YggdrasilRequestException {
        JsonObject body = sessionBody(account);
        if (requestUser) body.addProperty("requestUser", true);
        if (account.getProfileUuid() != null) {
            JsonObject selected = new JsonObject();
            selected.addProperty("id", UuidUtil.toUnsigned(account.getProfileUuid()));
            if (account.getProfileName() != null) selected.addProperty("name", account.getProfileName());
            body.add("selectedProfile", selected);
        }
        applyResponse(account, http.postJson(provider, provider.authUrl("/refresh"), body));
    }

    private static JsonObject sessionBody(ClientAccount account) {
        JsonObject body = new JsonObject();
        body.addProperty("accessToken", account.getAccessToken());
        if (account.getClientToken() != null) body.addProperty("clientToken", account.getClientToken());
        return body;
    }

    private static void applyResponse(ClientAccount account, JsonObject response) {
        String accessToken = response.get("accessToken")
            .getAsString();
        String clientToken = response.get("clientToken")
            .getAsString();
        if (response.has("selectedProfile") && !response.get("selectedProfile")
            .isJsonNull()) {
            applyProfile(account, response.getAsJsonObject("selectedProfile"));
        }
        account.setAccessToken(accessToken);
        account.setClientToken(clientToken);
    }

    private static void applyProfile(ClientAccount account, JsonObject profile) {
        UUID uuid = UuidUtil.fromUnsigned(
            profile.get("id")
                .getAsString());
        String name = profile.get("name")
            .getAsString();
        account.setProfileUuid(uuid);
        account.setProfileName(name);
    }

    void invalidate(ClientProvider provider, ClientAccount account) throws IOException, YggdrasilRequestException {
        JsonObject body = new JsonObject();
        body.addProperty("accessToken", account.getAccessToken());
        body.addProperty("clientToken", account.getClientToken());
        http.postJson(provider, provider.authUrl("/invalidate"), body);
    }
}
