package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.PopupPalette.*;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

final class LauncherWarning extends AccountPopup {
    private final Runnable confirm;

    LauncherWarning(Screen parent, Runnable confirm) {
        super(parent, "Can't open saved sign-ins");
        this.confirm = confirm;
    }

    @Override
    protected void init() {
        frame(72);
        int half = (inner - FORM_GAP) / 2;
        button(left, bottom - CONTROL_HEIGHT, half, "Cancel", false, this::onClose);
        button(left + half + FORM_GAP, bottom - CONTROL_HEIGHT, half, "Use Launcher", true, confirm);
    }

    @Override
    protected void content(GuiGraphics g) {
        g.drawString(font, "Wawel Auth can't check your selection.", left, top + 17, TEXT_SECONDARY);
        g.drawString(font, "Join with the launcher account?", left, top + 32, TEXT_PRIMARY);
    }
}
