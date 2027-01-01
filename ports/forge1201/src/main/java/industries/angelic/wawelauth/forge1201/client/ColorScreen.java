package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.CapeColorPopup.*;

import java.util.function.IntConsumer;

import industries.angelic.wawelauth.client.gui.CapeColorPopup;
import industries.angelic.wawelauth.client.gui.CapeEditor;
import industries.angelic.wawelauth.client.gui.PopupView;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

final class ColorScreen extends SharedPopupScreen implements CapeColorPopup.Surface {
    private final CapeScreen creator;
    private final CapeColorPopup popup;
    private boolean returning;
    private EditBox hex;

    ColorScreen(CapeScreen creator, int initial, IntConsumer picked) {
        super(CapeEditor.KEY + "color");
        this.creator = creator;
        popup = new CapeColorPopup(initial, picked, this::returnToEditor, value -> hex.setValue(value));
    }

    @Override protected PopupView createView() { return popup; }

    @Override protected void init() {
        if (creator.width != width || creator.height != height) creator.resize(minecraft, width, height);
        super.init();
    }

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
        returning = true;
        minecraft.setScreen(creator);
    }

    @Override public void removed() {
        if (!returning) creator.release();
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (key != GLFW.GLFW_KEY_ENTER && key != GLFW.GLFW_KEY_KP_ENTER) return super.keyPressed(key, scan, modifiers);
        popup.submit();
        return true;
    }

    @Override public int textWidth(String value) { return font.width(value); }

    @Override public void renderBackground(GuiGraphics g) {
        // The live creator is already visible below the dialog.
    }

    @Override public void render(GuiGraphics g, int mx, int my, float tick) {
        creator.render(g, -10000, -10000, tick);
        // The player preview writes depth above the creator's controls.
        g.pose().pushPose();
        try {
            g.pose().translate(0, 0, 250);
            super.render(g, mx, my, tick);
        } finally {
            g.pose().popPose();
        }
    }
}
