package industries.angelic.wawelauth.mc1201.client;

import static industries.angelic.wawelauth.client.gui.CapeColorPopup.*;

import java.util.function.IntConsumer;

import industries.angelic.wawelauth.client.gui.CapeColorPopup;
import industries.angelic.wawelauth.client.gui.CapeEditor;
import industries.angelic.wawelauth.client.gui.PopupView;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

final class ColorScreen extends SharedPopupScreen implements CapeColorPopup.Surface {
    private final CapeScreen creator;
    private final CapeColorPopup popup;
    private EditBox hex;

    ColorScreen(CapeScreen creator, int initial, IntConsumer picked) {
        super(CapeEditor.KEY + "color");
        this.creator = creator;
        popup = new CapeColorPopup(initial, picked, this::returnToEditor, value -> hex.setValue(value));
    }

    @Override protected PopupView createView() { return popup; }

    @Override protected void bindFields() {
        if (hex == null) {
            hex = new EditBox(font, popup.hexX(), popup.hexY(), HEX_WIDTH, HEX_HEIGHT, Component.literal("Hex"));
            hex.setBordered(false);
            hex.setMaxLength(HEX_LENGTH);
            hex.setValue(popup.formatted());
            hex.setResponder(raw -> {
                boolean focused = hex.isFocused();
                popup.edited(raw);
                if (focused) setFocused(hex);
            });
        }
        hex.setPosition(popup.hexX(), popup.hexY());
        addRenderableWidget(hex);
    }

    private void returnToEditor() {
        returnTo(creator);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 0) {
            // The borderless text starts inside the field and its native box extends below it.
            if (popup.hexHit((int) x, (int) y)) {
                double cursor = Math.max(popup.hexX(), Math.min(x, popup.hexX() + HEX_WIDTH - 1));
                return super.mouseClicked(cursor, popup.hexY(), button);
            }
            if (getFocused() == hex) setFocused(null);
            if (hex.isMouseOver(x, y)) return false;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (key != GLFW.GLFW_KEY_ENTER && key != GLFW.GLFW_KEY_KP_ENTER) return super.keyPressed(key, scan, modifiers);
        popup.submit();
        return true;
    }

    @Override public int textWidth(String value) { return font.width(value); }
}
