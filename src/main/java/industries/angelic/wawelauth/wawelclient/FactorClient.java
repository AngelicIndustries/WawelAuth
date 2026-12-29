package industries.angelic.wawelauth.wawelclient;

import java.io.IOException;
import java.net.URI;
import java.util.concurrent.CompletableFuture;

import com.google.gson.JsonObject;

import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilHttpClient;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilRequestException;

/** One credential dialog. Never let a remote response choose a destination for a proof. */
public final class FactorClient {

    private final AccountManager accounts;
    private final ClientProvider provider;
    private final long id;
    private final String user;
    private final String origin;
    private final YggdrasilHttpClient http;
    private String session;
    private String ticket;

    FactorClient(AccountManager accounts, ClientProvider provider, ClientAccount account, YggdrasilHttpClient http) {
        this.accounts = accounts;
        this.provider = provider;
        this.http = http;
        id = account.getId();
        user = account.getUserUuid();
        origin = issuer(provider);
    }

    static String issuer(ClientProvider provider) {
        if (provider == null || provider.getApiRoot() == null || provider.getAuthServerUrl() == null) return null;
        String root = provider.getApiRoot()
            .replaceFirst("/+$", "");
        try {
            URI uri = URI.create(root);
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                && uri.getUserInfo() == null
                && uri.getQuery() == null
                && uri.getFragment() == null
                && provider.authUrl("")
                    .equals(root + "/authserver"))
                return root;
        } catch (IllegalArgumentException ignored) {}
        return null;
    }

    static String ticket(ClientProvider provider, JsonObject response) throws IOException {
        String origin = issuer(provider);
        if (origin == null || !response.has("issuer")
            || !origin.equals(
                response.get("issuer")
                    .getAsString())
            || !response.has("wawelFactor")
            || !"1".equals(
                response.get("wawelFactor")
                    .getAsString())
            || response.has("accessToken")
            || !response.has("challenge")
            || !response.get("challenge")
                .getAsString()
                .matches("[a-f0-9-]{36}"))
            throw new IOException("Unexpected verification challenge.");
        return response.get("challenge")
            .getAsString();
    }

    static JsonObject post(YggdrasilHttpClient http, ClientProvider provider, String origin, String action,
        JsonObject body) throws IOException, YggdrasilRequestException {
        if (origin == null || !origin.equals(issuer(provider)))
            throw new IOException("Verification requires the configured HTTPS provider.");
        return http.postJson(provider, origin + "/authserver/factor/" + action, body);
    }

    public String issuer() {
        return origin;
    }

    private JsonObject request(String action, String password, String code) throws Exception {
        ClientAccount current = accounts.factorAccount(provider, id, user, "status".equals(action));
        if (session == null && "status".equals(action)) session = current.getAccessToken();
        if (session == null || !session.equals(current.getAccessToken()))
            throw new IOException("Session changed. Reopen settings.");
        JsonObject body = new JsonObject();
        body.addProperty("accessToken", session);
        body.addProperty("clientToken", current.getClientToken());
        if (password != null) body.addProperty("currentPassword", password);
        if (code != null) body.addProperty("code", code.trim());
        if (ticket != null) body.addProperty("challenge", ticket);
        return post(http, provider, origin, action, body);
    }

    public CompletableFuture<Boolean> enabled() {
        return accounts.schedule(
            () -> request("status", null, null).get("enabled")
                .getAsBoolean());
    }

    public static final class Setup {

        public final String key, username;

        private Setup(String key, String username) {
            this.key = key;
            this.username = username;
        }
    }

    public CompletableFuture<Setup> enroll(String password) {
        return accounts.schedule(() -> {
            JsonObject response = request("enroll", password, null);
            ticket = ticket(provider, response);
            String key = response.get("secret")
                .getAsString();
            if (!key.matches("[A-Z2-7]{32}")) throw new IOException("Invalid setup key.");
            return new Setup(
                key,
                response.get("username")
                    .getAsString());
        });
    }

    public CompletableFuture<String[]> confirm(String code) {
        return accounts.schedule(() -> {
            JsonObject response = request("confirm", null, code);
            ticket = null;
            accounts.expireFactorSession(id, session);
            String[] codes = new String[8];
            for (int i = 0; i < codes.length; i++) codes[i] = response.getAsJsonArray("recoveryCodes")
                .get(i)
                .getAsString();
            return codes;
        });
    }

    public CompletableFuture<Void> disable(String password, String code) {
        return accounts.schedule(() -> {
            request("disable", password, code);
            accounts.expireFactorSession(id, session);
            return null;
        });
    }

    public void close() {
        accounts.schedule(() -> {
            if (ticket != null) request("cancel", null, null);
            return null;
        });
    }
}
