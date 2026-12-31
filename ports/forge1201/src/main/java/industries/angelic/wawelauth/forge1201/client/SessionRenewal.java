package industries.angelic.wawelauth.forge1201.client;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;

import com.google.gson.JsonObject;
import industries.angelic.wawelauth.wawelclient.oauth.DeviceAuthorization;
import industries.angelic.wawelauth.wawelclient.oauth.DeviceAuthorization.LoginResult;
import industries.angelic.wawelauth.wawelcore.data.UuidUtil;

final class SessionRenewal {
    static final DeviceAuthorization.Http HTTP = (url, mime, body, bearer) -> {
        var connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
        connection.setRequestProperty("User-Agent", "WawelAuth");
        return DeviceAuthorization.exchange(connection, mime, body, bearer);
    };

    private SessionRenewal() {}

    static LoginResult renew(TrustedProvider provider, LoginResult session, DeviceAuthorization.Http http)
            throws IOException {
        LoginResult next;
        if (provider.browser() != null) {
            String refresh = session.getRefreshToken();
            if (refresh == null || refresh.isBlank()) throw new IOException("Sign in again");
            next = new DeviceAuthorization(provider.browser()).renew(http, refresh,
                session.getProfileUuid(), session.getProfileName());
        } else {
            String client = session.getClientToken();
            if (client == null || client.isBlank()) throw new IOException("Sign in again");
            var profile = new JsonObject();
            profile.addProperty("id", UuidUtil.toUnsigned(session.getProfileUuid()));
            profile.addProperty("name", session.getProfileName());
            var body = new JsonObject();
            body.addProperty("accessToken", session.getAccessToken());
            body.addProperty("clientToken", client);
            body.add("selectedProfile", profile);
            var response = http.request(provider.apiRoot() + "/authserver/refresh", "application/json",
                body.toString(), null);
            var selected = response.getAsJsonObject("selectedProfile");
            if (selected == null || !client.equals(response.get("clientToken").getAsString()))
                throw new IOException("Unexpected refresh result");
            next = new LoginResult(selected.get("name").getAsString(),
                UuidUtil.fromUnsigned(selected.get("id").getAsString()), response.get("accessToken").getAsString(),
                null, client);
        }
        // The login hello already went out with the original identity.
        if (!session.getProfileUuid().equals(next.getProfileUuid())
            || !session.getProfileName().equals(next.getProfileName()) || next.getAccessToken().isBlank())
            throw new IOException("Unexpected profile");
        return next;
    }
}
