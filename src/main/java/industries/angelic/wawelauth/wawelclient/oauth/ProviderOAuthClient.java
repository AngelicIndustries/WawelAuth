package industries.angelic.wawelauth.wawelclient.oauth;

import java.io.IOException;
import java.util.UUID;
import java.util.function.Consumer;

import net.minecraft.util.StatCollector;

import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxySettings;
import industries.angelic.wawelauth.wawelclient.http.ProviderProxySupport;
import industries.angelic.wawelauth.wawelcore.util.StringUtil;

/** Legacy browser, provider proxy and account renewal adapter. */
public abstract class ProviderOAuthClient extends DeviceAuthorization implements DeviceOAuthClient {

    protected ProviderOAuthClient(Provider service) {
        super(service);
    }

    public abstract boolean supports(String providerName);

    public final boolean supports(ClientProvider provider) {
        return provider != null && supports(provider.getName());
    }

    private Http transport(ClientProvider provider, Consumer<String> status) {
        ProviderProxySettings proxy = provider == null ? null : provider.getProxySettings();
        return (url, mime, body, bearer) -> {
            if (bearer != null && status != null) {
                status.accept(
                    StatCollector.translateToLocal(
                        service == Provider.ELY_BY ? "wawelauth.gui.login.status.oauth_profile"
                            : "wawelauth.gui.login.status.oauth_minecraft_token"));
            }
            try (ProviderProxySupport.AuthContext ignored = ProviderProxySupport.enterAuthContext(proxy)) {
                return exchange(OAuthHttpSupport.openConnection(url, proxy), mime, body, bearer);
            }
        };
    }

    @Override
    public final LoginResult loginInteractive(ClientProvider provider, String loginHint, Consumer<String> statusSink,
        Consumer<String> deviceCodeSink) throws IOException {
        Consumer<String> status = statusSink != null ? statusSink : s -> {};
        Consumer<String> code = deviceCodeSink != null ? deviceCodeSink : s -> {};
        code.accept(null);
        status.accept(StatCollector.translateToLocal("wawelauth.gui.login.status.oauth_request_device_code"));
        Http http = transport(provider, status);
        Prompt prompt = begin(http, true);
        code.accept(prompt.userCode);
        status.accept(StatCollector.translateToLocal("wawelauth.gui.login.status.oauth_open_browser"));
        OAuthHttpSupport.openBrowser(prompt.page.toString());
        status.accept(
            String.format(
                StatCollector.translateToLocal("wawelauth.gui.login.status.oauth_waiting_code"),
                prompt.userCode));
        try {
            return await(http, prompt, () -> false);
        } catch (CodeExpiredException expired) {
            throw new IOException(StatCollector.translateToLocal("wawelauth.gui.login.error.oauth_timeout"));
        } catch (HttpStatusException failure) {
            if (!failure.denied() && !failure.expired()) throw failure;
            throw new IOException(
                StatCollector.translateToLocalFormatted(
                    "wawelauth.gui.login.error.oauth_failed",
                    failure.denied() ? "access_denied" : "expired_token"));
        }
    }

    @Override
    public final LoginResult refreshFromToken(String refreshToken, ClientProvider provider, UUID profileUuid,
        String profileName, String currentAccessToken, Consumer<String> statusSink) throws IOException {
        if (StringUtil.trimToNull(refreshToken) == null) {
            throw new IOException(
                StatCollector.translateToLocal("wawelauth.gui.login.error.oauth_missing_refresh_token"));
        }
        if (statusSink != null) {
            statusSink.accept(StatCollector.translateToLocal("wawelauth.gui.login.status.oauth_refreshing"));
        }
        return renew(transport(provider, statusSink), refreshToken, profileUuid, profileName);
    }

    @Override
    public boolean supportsProfileValidation() {
        return service == Provider.ELY_BY;
    }

    @Override
    public MinecraftProfile fetchProfile(String accessToken, ClientProvider provider) throws IOException {
        return elyProfile(transport(provider, null), accessToken);
    }
}
