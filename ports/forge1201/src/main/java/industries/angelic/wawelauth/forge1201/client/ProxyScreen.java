package industries.angelic.wawelauth.forge1201.client;

import static net.minecraft.client.resources.language.I18n.get;

import industries.angelic.wawelauth.client.gui.ProxyEditorTarget;
import industries.angelic.wawelauth.client.gui.ProxyPopup;
import net.minecraft.client.gui.screens.Screen;

final class ProxyScreen extends FormScreen {
    private final Screen parent;
    private final ProxyEditorTarget target;

    ProxyScreen(Screen parent, ProxyEditorTarget target) {
        super(get(ProxyPopup.TITLE));
        this.parent = parent;
        this.target = target;
    }

    @Override protected ProxyPopup form() {
        return new ProxyPopup(this, target, null, () -> minecraft.setScreen(parent));
    }
}
