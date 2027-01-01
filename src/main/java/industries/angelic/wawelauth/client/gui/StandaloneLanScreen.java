package industries.angelic.wawelauth.client.gui;

import java.io.File;

import industries.angelic.wawelauth.wawelclient.WawelClient;

final class StandaloneLanScreen extends LegacyPopupScreen {

    private final File world;
    private final Runnable back;

    StandaloneLanScreen(File world, Runnable back) {
        this.world = world;
        this.back = back;
    }

    @Override
    protected PopupView createView() {
        WawelClient client = WawelClient.instance();
        return new LanAccessPopup(world, client == null ? null : client.getProviderRegistry(), back, null, back);
    }
}
