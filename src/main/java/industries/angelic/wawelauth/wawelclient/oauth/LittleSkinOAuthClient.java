package industries.angelic.wawelauth.wawelclient.oauth;

import industries.angelic.wawelauth.wawelclient.BuiltinProviders;

public class LittleSkinOAuthClient extends ProviderOAuthClient {

    public LittleSkinOAuthClient() {
        super(Provider.LITTLE_SKIN);
    }

    @Override
    public boolean supports(String providerName) {
        return BuiltinProviders.isLittleSkinProvider(providerName);
    }
}
