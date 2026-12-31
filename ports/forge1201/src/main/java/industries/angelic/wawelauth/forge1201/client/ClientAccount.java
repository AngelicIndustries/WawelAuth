package industries.angelic.wawelauth.forge1201.client;

import java.io.IOException;
import java.net.Proxy;
import java.util.Optional;
import java.util.UUID;

import com.mojang.authlib.Agent;
import com.mojang.authlib.Environment;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.exceptions.AuthenticationException;
import com.mojang.authlib.exceptions.InvalidCredentialsException;
import com.mojang.authlib.yggdrasil.YggdrasilAuthenticationService;
import industries.angelic.wawelauth.wawelclient.oauth.DeviceAuthorization.Http;
import industries.angelic.wawelauth.wawelclient.oauth.DeviceAuthorization.LoginResult;
import net.minecraft.client.User;

/** Keep provider credentials private to the service that issued them. */
public final class ClientAccount {
    final TrustedProvider provider;
    private final GameProfile profile;
    private volatile LoginResult session;
    private final User identity;

    private ClientAccount(TrustedProvider provider, LoginResult session) {
        this.provider = provider;
        this.session = session;
        profile = new GameProfile(session.getProfileUuid(), session.getProfileName());
        identity = new User(profile.getName(), profile.getId().toString(), "", Optional.empty(),
            Optional.empty(), User.Type.MOJANG);
    }

    LoginResult session() {
        return session;
    }

    private static YggdrasilAuthenticationService service(TrustedProvider provider, String client) {
        String root = provider.apiRoot();
        Environment environment = Environment.create(root + "/authserver", root + "/api",
            root + "/sessionserver", root + "/minecraftservices", provider.name());
        return new YggdrasilAuthenticationService(Proxy.NO_PROXY, client, environment);
    }

    static ClientAccount authorized(TrustedProvider provider, LoginResult result) {
        if (result.getProfileUuid() == null || result.getAccessToken().isBlank()
            || !result.getProfileName().matches("[A-Za-z0-9_]{1,16}")) throw new IllegalArgumentException("Invalid profile");
        return new ClientAccount(provider, result);
    }

    static ClientAccount login(TrustedProvider provider, String username, String password) {
        if (provider.browser() != null) throw new IllegalStateException("Use browser sign-in.");
        try {
            String client = UUID.randomUUID().toString();
            var service = service(provider, client);
            var auth = service.createUserAuthentication(Agent.MINECRAFT);
            auth.setUsername(username);
            auth.setPassword(password);
            auth.logIn();
            GameProfile profile = auth.getSelectedProfile();
            if (profile != null && profile.getId() != null && profile.getName() != null
                && profile.getName().matches("[A-Za-z0-9_]{1,16}") && auth.canPlayOnline()) {
                return authorized(provider, new LoginResult(profile.getName(), profile.getId(),
                    auth.getAuthenticatedToken(), null, client));
            }
        } catch (AuthenticationException | RuntimeException ignored) {
            // Provider errors can contain user input. Keep the form message local.
        }
        throw new IllegalStateException("Sign-in failed. Check your account.");
    }

    public User identity() {
        return identity;
    }

    void join(String serverId, AccountBook book) throws AuthenticationException, IOException {
        if (TrustedProvider.configured().stream().noneMatch(p -> p.apiRoot().equals(provider.apiRoot())))
            throw new IOException("Provider no longer configured");
        var sessions = service(provider, UUID.randomUUID().toString()).createMinecraftSessionService();
        join(token -> sessions.joinServer(profile, token, serverId), book, SessionRenewal.HTTP);
    }

    interface Join {
        void send(String token) throws AuthenticationException;
    }

    synchronized void join(Join request, AccountBook book, Http http)
            throws AuthenticationException, IOException {
        try {
            request.send(session.getAccessToken());
        } catch (InvalidCredentialsException expired) {
            if (!book.remembered(this)) throw expired;
            LoginResult renewed = SessionRenewal.renew(provider, session, http);
            book.rotate(this, renewed);
            request.send(session.getAccessToken());
        }
    }

    void replace(LoginResult next) {
        session = next;
    }

    public String issuer() {
        return provider.apiRoot() + "/sessionserver";
    }
}
