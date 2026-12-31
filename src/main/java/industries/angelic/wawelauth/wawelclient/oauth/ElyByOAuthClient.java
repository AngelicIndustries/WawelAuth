package industries.angelic.wawelauth.wawelclient.oauth;

import industries.angelic.wawelauth.wawelclient.BuiltinProviders;

public class ElyByOAuthClient extends ProviderOAuthClient {

    public ElyByOAuthClient() {
        super(Provider.ELY_BY);
    }

    @Override
    public boolean supports(String providerName) {
        return BuiltinProviders.isElyByProvider(providerName);
    }
}
