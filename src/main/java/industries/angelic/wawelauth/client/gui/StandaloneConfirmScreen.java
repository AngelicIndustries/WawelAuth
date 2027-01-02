package industries.angelic.wawelauth.client.gui;

import java.util.function.IntConsumer;

import net.minecraft.client.gui.GuiScreen;

import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.client.auth.ProviderEditor;
import industries.angelic.wawelauth.wawelclient.ProviderForms;
import industries.angelic.wawelauth.wawelclient.ServerBindingPersistence;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;

final class StandaloneConfirmScreen extends LegacyPopupScreen implements ConfirmPopup.Surface {

    private final ConfirmPopup popup;

    StandaloneConfirmScreen(GuiScreen parent, ConfirmPopup.Prompt prompt, IntConsumer answer) {
        popup = new ConfirmPopup(this, prompt, choice -> {
            mc.displayGuiScreen(parent);
            answer.accept(choice);
        });
    }

    @Override
    protected PopupView createView() {
        return popup;
    }

    @Override
    public void face(ConfirmPopup.Portrait portrait, int x, int y, int size) {
        AccountFace.draw(portrait.name, portrait.profile, portrait.provider, x, y, size, size, 1f);
    }

    static GuiScreen removeProvider(GuiScreen parent, String name) {
        WawelClient client = WawelClient.instance();
        ClientProvider provider = client == null ? null : client.resolveProviderByName(name);
        if (provider == null) return parent;
        ProviderEditor editor = new ProviderForms(
            client.getProviderRegistry(),
            () -> WawelClient.instance() == client ? client.getProviderRegistry() : null).edit(provider);
        if (!editor.editable) return parent;
        return new StandaloneConfirmScreen(parent, ConfirmPopup.removeProvider(name), choice -> {
            if (choice == 1) {
                try {
                    ClientProvider current = client.getProviderRegistry()
                        .getProvider(name);
                    if (ServerBindingPersistence.stillUnused(current)) editor.remove();
                } catch (RuntimeException e) {
                    WawelAuth.LOG.warn("Failed to remove local provider '{}': {}", name, e.getMessage());
                }
            }
        });
    }
}
