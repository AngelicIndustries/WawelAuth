package industries.angelic.wawelauth.wawelclient.oauth;

import java.io.IOException;
import java.util.UUID;
import java.util.function.Consumer;

import industries.angelic.wawelauth.wawelclient.data.ClientProvider;

/** Operations used by the account lifecycle, independent of the device code transport. */
public interface DeviceOAuthClient {

    ProviderOAuthClient.LoginResult loginInteractive(ClientProvider provider, String loginHint,
        Consumer<String> statusSink, Consumer<String> deviceCodeSink) throws IOException;

    ProviderOAuthClient.LoginResult refreshFromToken(String refreshToken, ClientProvider provider, UUID profileUuid,
        String profileName, String currentAccessToken, Consumer<String> statusSink) throws IOException;

    boolean supportsProfileValidation();

    ProviderOAuthClient.MinecraftProfile fetchProfile(String accessToken, ClientProvider provider) throws IOException;
}
