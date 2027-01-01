package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.PopupPalette.*;

import industries.angelic.wawelauth.client.picker.AccountPicker;
import industries.angelic.wawelauth.wawelclient.WorldChoice;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class WorldPicker extends AccountPopup {
    private final WorldChoice world;
    private AccountPicker picker;
    private int page;
    private boolean failed;

    WorldPicker(Screen parent, WorldChoice world, String name) {
        super(parent, (name.isBlank() ? Component.translatable("wawelauth.gui.new_world.title")
            : Component.translatable("wawelauth.gui.world_picker.title", name)).getString());
        this.world = world;
    }

    @Override protected void init() {
        picker = world.open(ClientAccounts.store().manager);
        int step = CONTROL_HEIGHT + FORM_GAP;
        int count = Math.max(1, (height - 110) / step);
        page = Math.min(page, picker.rows.size() / count);
        int start = page * count, end = Math.min(start + count, picker.rows.size() + 1);
        boolean saved = world.directory() != null;
        frame(36 + (saved ? step : 0) + step * (end - start) + (picker.rows.size() >= count ? step : 0) + (failed ? 16 : 0));
        int y = top + 18;
        for (int i = start; i < end; i++, y += step) {
            var row = i == 0 ? null : picker.rows.get(i - 1);
            String label = row == null ? minecraft.getUser().getName() + "   (Launcher)"
                : row.name + "   (" + row.providerLabel + ")";
            boolean active = picker.selectedId == (row == null ? -1 : row.id);
            button(left, y, inner, (active ? "> " : "") + label, active, () -> select(row));
        }
        if (picker.rows.size() >= count) {
            button(left, y, 18, "<", false, () -> { page--; rebuildWidgets(); }).active = page > 0;
            button(left + inner - 18, y, 18, ">", false, () -> { page++; rebuildWidgets(); }).active = end <= picker.rows.size();
        }
        if (saved) button(left, bottom - CONTROL_HEIGHT - step, inner,
            Component.translatable(LanAccessScreen.KEY + "button").getString(), false,
            () -> minecraft.setScreen(new LanAccessScreen(this, world.directory())));
        int half = (inner - FORM_GAP) / 2;
        button(left, bottom - CONTROL_HEIGHT, half, Component.translatable("gui.cancel").getString(), false, this::onClose);
        button(left + half + FORM_GAP, bottom - CONTROL_HEIGHT, half,
            Component.translatable("wawelauth.gui.common.manage_accounts").getString(),
            false, () -> minecraft.setScreen(new ManagerScreen(this, null)));
    }

    private void select(AccountPicker.Row row) {
        if (world.select(ClientAccounts.store().manager, picker, row)) onClose();
        else {
            failed = true;
            rebuildWidgets();
        }
    }

    @Override protected void content(GuiGraphics g) {
        if (failed) g.drawString(font, "Could not save the account. Try again.", left, bottom - (world.directory() == null ? 31 : 55), DANGER);
    }
}
