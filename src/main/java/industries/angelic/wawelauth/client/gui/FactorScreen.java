package industries.angelic.wawelauth.client.gui;

import industries.angelic.wawelauth.wawelclient.FactorClient;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;

final class FactorScreen extends LegacyFormScreen {

    private final FactorFlow flow;
    private final String profile;
    private final Runnable back;

    FactorScreen(ClientAccount account, FactorClient service, Runnable back) {
        this.back = back;
        profile = account.getProfileName();
        flow = new FactorFlow(service);
    }

    @Override
    protected FactorPopup form() {
        return new FactorPopup(this, profile, flow, back);
    }
}
