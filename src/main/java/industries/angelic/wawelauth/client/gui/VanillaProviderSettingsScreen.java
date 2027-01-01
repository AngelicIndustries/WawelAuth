package industries.angelic.wawelauth.client.gui;

import java.util.function.BiConsumer;

import industries.angelic.wawelauth.client.auth.ProviderEditor;

final class VanillaProviderSettingsScreen extends LegacyFormScreen {

    private final ProviderEditor editor;
    private final String address;
    private final BiConsumer<String, Boolean> result;

    VanillaProviderSettingsScreen(ProviderEditor editor, String address, BiConsumer<String, Boolean> result) {
        this.editor = editor;
        this.address = address;
        this.result = result;
    }

    @Override
    protected ProviderSettingsPopup form() {
        return new ProviderSettingsPopup(this, editor, address, result);
    }
}
