package industries.angelic.wawelauth.wawelclient;

import java.io.IOException;
import java.util.UUID;
import java.util.function.Consumer;

import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilRequestException;
import industries.angelic.wawelauth.wawelclient.oauth.DeviceOAuthClient;
import industries.angelic.wawelauth.wawelclient.oauth.MicrosoftOAuthClient;
import industries.angelic.wawelauth.wawelclient.oauth.ProviderOAuthClient;
import industries.angelic.wawelauth.wawelcore.data.UuidUtil;
import industries.angelic.wawelauth.wawelcore.util.StringUtil;

/** Maps interactive login and renewal results to the same stored profile. */
abstract class OAuthSession extends AccountSession {

    abstract void login(ClientProvider provider, ClientAccount account, String hint, Consumer<String> status,
        Consumer<String> deviceCode) throws IOException;

    static void profile(ClientAccount account, UUID uuid, String name) {
        account.setUserUuid(UuidUtil.toUnsigned(uuid));
        account.setProfileUuid(uuid);
        account.setProfileName(name);
    }

    @Override
    String refreshUnavailableReason(ClientAccount account) {
        return StringUtil.trimToNull(account.getRefreshToken()) == null ? "Missing OAuth refresh token" : null;
    }

    static final class Microsoft extends OAuthSession {

        private final MicrosoftOAuthClient client;

        Microsoft(MicrosoftOAuthClient client) {
            this.client = client;
        }

        @Override
        void login(ClientProvider provider, ClientAccount account, String hint, Consumer<String> status,
            Consumer<String> deviceCode) throws IOException {
            apply(account, client.loginInteractive(provider, status));
        }

        @Override
        void validate(ClientProvider provider, ClientAccount account) throws IOException {
            MicrosoftOAuthClient.MinecraftProfile profile = client
                .fetchMinecraftProfile(account.getAccessToken(), provider);
            profile(account, profile.getUuid(), profile.getName());
        }

        @Override
        String refreshUnavailableReason(ClientAccount account) {
            return StringUtil.trimToNull(account.getRefreshToken()) == null ? "Missing Microsoft refresh token" : null;
        }

        @Override
        void refresh(ClientProvider provider, ClientAccount account) throws IOException {
            apply(account, client.refreshFromToken(account.getRefreshToken(), provider, s -> {}));
        }

        private void apply(ClientAccount account, MicrosoftOAuthClient.LoginResult result) {
            profile(account, result.getProfileUuid(), result.getProfileName());
            account.setAccessToken(result.getMinecraftAccessToken());
            account.setRefreshToken(result.getMicrosoftRefreshToken());
        }

        @Override
        boolean isRejection(Exception failure) {
            return failure instanceof MicrosoftOAuthClient.HttpStatusException
                && isAuthFailureStatus(((MicrosoftOAuthClient.HttpStatusException) failure).getStatusCode());
        }
    }

    static final class Device extends OAuthSession {

        private final DeviceOAuthClient client;
        private final YggdrasilSession yggdrasil;

        Device(DeviceOAuthClient client, YggdrasilSession yggdrasil) {
            this.client = client;
            this.yggdrasil = yggdrasil;
        }

        @Override
        void login(ClientProvider provider, ClientAccount account, String hint, Consumer<String> status,
            Consumer<String> deviceCode) throws IOException {
            apply(account, client.loginInteractive(provider, hint, status, deviceCode));
        }

        @Override
        void validate(ClientProvider provider, ClientAccount account) throws IOException, YggdrasilRequestException {
            if (client.supportsProfileValidation()) {
                ProviderOAuthClient.MinecraftProfile profile = client.fetchProfile(account.getAccessToken(), provider);
                profile(account, profile.getUuid(), profile.getName());
            } else {
                yggdrasil.validate(provider, account);
            }
        }

        @Override
        void refresh(ClientProvider provider, ClientAccount account) throws IOException {
            apply(
                account,
                client.refreshFromToken(
                    account.getRefreshToken(),
                    provider,
                    account.getProfileUuid(),
                    account.getProfileName(),
                    account.getAccessToken(),
                    s -> {}));
        }

        private void apply(ClientAccount account, ProviderOAuthClient.LoginResult result) {
            profile(account, result.getProfileUuid(), result.getProfileName());
            account.setAccessToken(result.getAccessToken());
            account.setRefreshToken(result.getRefreshToken());
            account.setClientToken(result.getClientToken());
        }

        @Override
        boolean isRejection(Exception failure) {
            if (failure instanceof ProviderOAuthClient.HttpStatusException) {
                return isAuthFailureStatus(((ProviderOAuthClient.HttpStatusException) failure).getStatusCode());
            }
            return super.isRejection(failure);
        }
    }
}
