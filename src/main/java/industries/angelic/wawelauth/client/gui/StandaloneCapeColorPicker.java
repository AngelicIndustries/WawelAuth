package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.client.gui.CapeColor.TRACK;
import static industries.angelic.wawelauth.client.gui.CapeColorPopup.*;

import java.util.function.IntConsumer;

import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.renderer.Tessellator;

import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

final class StandaloneCapeColorPicker extends LegacyPopupScreen implements CapeColorPopup.Surface {

    private final StandaloneCapeCreator parent;
    private final CapeColorPopup popup;
    private boolean returning;
    private GuiTextField hex;

    StandaloneCapeColorPicker(StandaloneCapeCreator parent, int color, IntConsumer picked) {
        this.parent = parent;
        popup = new CapeColorPopup(color, picked, this::returnToEditor, value -> hex.setText(value));
    }

    @Override
    protected PopupView createView() {
        return popup;
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        if (parent.width != width || parent.height != height) parent.setWorldAndResolution(mc, width, height);
        super.initGui();
    }

    @Override
    protected void bindFields() {
        if (hex == null) {
            hex = new GuiTextField(fontRendererObj, popup.hexX(), popup.hexY(), HEX_WIDTH, HEX_HEIGHT);
            hex.setEnableBackgroundDrawing(false);
            hex.setMaxStringLength(HEX_LENGTH);
            hex.setText(popup.formatted());
        }
        hex.xPosition = popup.hexX();
        hex.yPosition = popup.hexY();
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        if (!returning) parent.releasePreview();
    }

    private void returnToEditor() {
        // Keep the existing preview alive across a normal dismissal. An unrelated screen change releases it.
        returning = true;
        try {
            mc.displayGuiScreen(parent);
        } finally {
            returning = false;
        }
    }

    @Override
    public void updateScreen() {
        hex.updateCursorCounter();
    }

    @Override
    protected void keyTyped(char c, int key) {
        if (key == Keyboard.KEY_ESCAPE) popup.close();
        else if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) popup.submit();
        else if (hex.textboxKeyTyped(c, key)) popup.edited(hex.getText());
    }

    @Override
    protected void mouseClicked(int mx, int my, int button) {
        if (popup.hexHit(mx, my)) {
            hex.mouseClicked(Math.max(popup.hexX(), Math.min(mx, popup.hexX() + HEX_WIDTH - 1)), popup.hexY(), button);
            return;
        }
        hex.setFocused(false);
        super.mouseClicked(mx, my, button);
    }

    @Override
    protected void drawBackdrop(float ticks) {
        parent.drawScreen(-10000, -10000, ticks);
        StandaloneBackdrop.dim(this);
    }

    @Override
    protected void drawFields(int x, int y) {
        hex.drawTextBox();
    }

    @Override
    public int textWidth(String value) {
        return fontRendererObj.getStringWidth(value);
    }

    @Override
    public void gradient(CapeColor color, int row, int start, int top) {
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        Tessellator tess = Tessellator.instance;
        tess.startDrawingQuads();
        for (int i = 0; i < TRACK; i++) {
            tess.setColorOpaque_I(color.trackColor(row, i / (float) (TRACK - 1)));
            tess.addVertex(start + i, top + 6, 0);
            tess.addVertex(start + i + 1, top + 6, 0);
            tess.addVertex(start + i + 1, top, 0);
            tess.addVertex(start + i, top, 0);
        }
        tess.draw();
        GL11.glEnable(GL11.GL_TEXTURE_2D);
    }
}
