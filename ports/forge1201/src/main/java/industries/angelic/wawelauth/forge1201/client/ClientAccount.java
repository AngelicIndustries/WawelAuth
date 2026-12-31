package industries.angelic.wawelauth.forge1201.client;

import java.net.Proxy;
import java.util.Optional;
import java.util.UUID;

import com.mojang.authlib.Agent;
import com.mojang.authlib.Environment;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.exceptions.AuthenticationException;
import com.mojang.authlib.minecraft.MinecraftSessionService;
import com.mojang.authlib.yggdrasil.YggdrasilAuthenticationService;
import net.minecraft.client.User;

/** Keep provider credentials private to the service that issued them. */
public final class ClientAccount {
    final TrustedProvider provider;
    private final GameProfile profile;
    private final MinecraftSessionService sessions;
    private final String accessToken;
    private final User identity;

    ClientAccount(TrustedProvider provider, GameProfile profile, MinecraftSessionService sessions, String token) {
        this.provider = provider;
        this.profile = profile;
        this.sessions = sessions;
        this.accessToken = token;
        this.identity = new User(profile.getName(), profile.getId().toString(), "", Optional.empty(),
            Optional.empty(), User.Type.MOJANG);
    }

    static ClientAccount login(TrustedProvider provider, String username, String password) {
        String root = provider.apiRoot();
        Environment environment = Environment.create(root + "/authserver", root + "/api",
            root + "/sessionserver", root + "/minecraftservices", provider.name());
        try {
            var service = new YggdrasilAuthenticationService(Proxy.NO_PROXY, UUID.randomUUID().toString(), environment);
            var auth = service.createUserAuthentication(Agent.MINECRAFT);
            auth.setUsername(username);
            auth.setPassword(password);
            auth.logIn();
            GameProfile profile = auth.getSelectedProfile();
            if (profile != null && profile.getId() != null && profile.getName() != null
                && profile.getName().matches("[A-Za-z0-9_]{1,16}") && auth.canPlayOnline()) {
                return new ClientAccount(provider, profile, service.createMinecraftSessionService(), auth.getAuthenticatedToken());
            }
        } catch (AuthenticationException | RuntimeException ignored) {
            // Provider errors can contain user input. Keep the form message local.
        }
        throw new IllegalStateException("Sign-in failed. Check your account.");
    }

    public User identity() {
        return identity;
    }

    public void join(String serverId) throws AuthenticationException {
        sessions.joinServer(profile, accessToken, serverId);
    }

    public boolean matches(GameProfile other) {
        return profile.getId().equals(other.getId()) && profile.getName().equals(other.getName());
    }
}
