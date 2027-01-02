package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.PopupPalette.*;

import industries.angelic.wawelauth.client.picker.AccountPicker;
import industries.angelic.wawelauth.wawelclient.WorldChoice;
import industries.angelic.wawelauth.client.gui.PickerPopup;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class WorldPicker extends AccountPickerScreen {
    private final WorldChoice world;
    private AccountPicker picker;
    private boolean failed;

    WorldPicker(Screen parent, WorldChoice world, String name) {
        super(parent, name.isBlank() ? Component.translatable("wawelauth.gui.new_world.title")
            : Component.translatable("wawelauth.gui.world_picker.title", name));
        this.world = world;
    }

    @Override protected PickerPopup createView() {
        picker = world.open(ClientAccounts.store().manager);
        var popup = new PickerPopup(picker, title.getString(), this::back,
            () -> minecraft.setScreen(new ManagerScreen(this, null)), this::select, this::manage);
        popup.worldFallback(ClientAccounts.store().worlds.fallback(
            world.directory(), WorldAccounts::launcher, ClientAccounts::singleplayerDefault));
        if (world.directory() != null) popup.dialog(LanAccessScreen.KEY + "button", () -> showOver(this, new LanAccessScreen(this, world.directory())));
        if (failed) popup.status("Could not save the account. Try again.", DANGER, null);
        return popup;
    }

    private void select(AccountPicker.Row row) {
        if (world.select(ClientAccounts.store().manager, picker, row)) onClose();
        else {
            failed = true;
            rebuildWidgets();
        }
    }
}
