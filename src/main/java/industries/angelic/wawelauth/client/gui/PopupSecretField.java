package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;

/** In-game prompts choose whether the field has a reveal control at each step. */
final class PopupSecretField extends VanillaSecretField {

    PopupSecretField(FontRenderer font) {
        super(font);
    }

    void place(int x, int y, int size, String key, boolean showEye) {
        hint(GuiText.tr(key));
        showControl(showEye);
        place(x, y, size);
    }

    void draw(Minecraft mc, int x, int y) {
        draw(x, y);
    }
}
