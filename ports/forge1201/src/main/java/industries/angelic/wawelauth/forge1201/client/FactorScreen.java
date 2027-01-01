package industries.angelic.wawelauth.forge1201.client;

import static net.minecraft.client.resources.language.I18n.get;

import industries.angelic.wawelauth.client.gui.FactorFlow;
import industries.angelic.wawelauth.client.gui.FactorPopup;
import industries.angelic.wawelauth.wawelclient.FactorClient;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import net.minecraft.client.gui.screens.Screen;

final class FactorScreen extends FormScreen {
    private final FactorFlow flow;
    private final String profile;
    private final Screen parent;

    FactorScreen(Screen parent, ClientAccount account, FactorClient service) {
        super(get("wawelauth.gui.factor.title"));
        this.parent = parent;
        profile = account.getProfileName();
        flow = new FactorFlow(service);
    }

    @Override protected FactorPopup form() {
        return new FactorPopup(this, profile, flow, () -> minecraft.setScreen(parent));
    }
}
