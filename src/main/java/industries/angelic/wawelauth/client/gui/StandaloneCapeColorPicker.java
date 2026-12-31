package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.client.gui.CapeColor.*;

import java.util.Locale;
import java.util.function.IntConsumer;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.renderer.Tessellator;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import industries.angelic.wawelauth.client.gui.PopupFrame.ButtonStyle;

/** Keep HSV state while editing black or grey, where RGB alone loses the previous hue. */
final class StandaloneCapeColorPicker extends GuiScreen {

    private static final int CANCEL = 0, DONE = 1, HSV = 2, RGB = 3;
    private final CapeColor color = new CapeColor();
    private final StandaloneCapeCreator parent;
    private final IntConsumer picked;
    private int x, y, dragging = -1;
    private boolean returning;
    private GuiTextField hex;
    private PopupFrame.Button hsvTab, rgbTab, done;

    StandaloneCapeColorPicker(StandaloneCapeCreator parent, int color, IntConsumer picked) {
        this.parent = parent;
        this.picked = picked;
        this.color.setRgb(color);
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        if (parent.width != width || parent.height != height) parent.setWorldAndResolution(mc, width, height);
        x = (width - WIDTH) / 2;
        y = (height - HEIGHT) / 2;
        dragging = -1;
        buttonList.clear();
        buttonList.add(hsvTab = new PopupFrame.Button(HSV, x + 99, y + 7, 34, 14, "HSV", ButtonStyle.NORMAL));
        buttonList.add(rgbTab = new PopupFrame.Button(RGB, x + 135, y + 7, 34, 14, "RGB", ButtonStyle.NORMAL));
        buttonList
            .add(new PopupFrame.Button(CANCEL, x + 7, y + 101, 64, 16, GuiText.tr("gui.cancel"), ButtonStyle.NORMAL));
        buttonList.add(
            done = new PopupFrame.Button(DONE, x + 105, y + 101, 64, 16, GuiText.tr("gui.done"), ButtonStyle.PRIMARY));
        if (hex == null) {
            hex = new GuiTextField(fontRendererObj, x + 35, y + 30, 94, 14);
            hex.setEnableBackgroundDrawing(false);
            hex.setMaxStringLength(8);
            refreshHex();
        }
        hex.xPosition = x + 35;
        hex.yPosition = y + 30;
        done.enabled = parseHex(hex.getText()) != null;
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

    private void refreshHex() {
        hex.setText(String.format(Locale.ROOT, "#%06X", color.rgb));
        done.enabled = true;
    }

    @Override
    public void updateScreen() {
        hex.updateCursorCounter();
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        switch (button.id) {
            case CANCEL:
                returnToEditor();
                break;
            case DONE:
                picked.accept(color.rgb);
                returnToEditor();
                break;
            case HSV:
                color.channels = false;
                break;
            case RGB:
                color.channels = true;
                break;
        }
    }

    @Override
    protected void keyTyped(char c, int key) {
        if (key == Keyboard.KEY_ESCAPE) returnToEditor();
        else if (key == Keyboard.KEY_RETURN && done.enabled) actionPerformed(done);
        else if (hex.textboxKeyTyped(c, key)) {
            Integer parsed = parseHex(hex.getText());
            done.enabled = parsed != null;
            if (parsed != null) color.setRgb(parsed);
        }
    }

    @Override
    protected void mouseClicked(int mx, int my, int button) {
        if (mx >= x + 31 && mx < x + 133 && my >= y + 27 && my < y + 41) {
            hex.mouseClicked(Math.max(x + 35, Math.min(mx, x + 128)), y + 30, button);
            return;
        }
        hex.setFocused(false);
        dragging = -1;
        int offset = my - y - 47;
        if (button == 0 && mx >= x + 21 && mx < x + 21 + TRACK && offset >= 0 && offset < 44 && offset % 16 < 12) {
            dragging = offset / 16;
            slide(mx);
        } else super.mouseClicked(mx, my, button);
    }

    private void slide(int mx) {
        color.slide(dragging, mx - x - 23);
        refreshHex();
    }

    @Override
    public void drawScreen(int mx, int my, float ticks) {
        parent.drawScreen(-10000, -10000, ticks);
        StandaloneBackdrop.dim(this);
        PopupFrame.draw(x, y, WIDTH, HEIGHT);
        if (dragging >= 0 && Mouse.isButtonDown(0)) slide(mx);
        else dragging = -1;
        hsvTab.selected = !color.channels;
        rgbTab.selected = color.channels;
        fontRendererObj.drawString(
            GuiText.ellipsizeToPixelWidth(GuiText.tr("wawelauth.gui.cape_creator.color"), 88),
            x + 7,
            y + 10,
            PopupFrame.THEME_LIGHTER);
        fontRendererObj.drawString("Hex", x + 7, y + 30, PopupFrame.TEXT_SECONDARY);
        drawRect(x + 31, y + 27, x + 133, y + 41, PopupFrame.FIELD);
        drawRect(x + 31, y + 40, x + 133, y + 41, done.enabled ? PopupFrame.accent() : PopupFrame.DANGER);
        hex.drawTextBox();
        drawRect(x + 139, y + 27, x + 169, y + 41, 0xFF000000 | color.rgb);
        for (int row = 0; row < 3; row++) drawSlider(row);
        super.drawScreen(mx, my, ticks);
    }

    private void drawSlider(int row) {
        int start = x + 21, top = y + 47 + row * 16;
        String label = (color.channels ? "RGB" : "HSV").substring(row, row + 1);
        float f = color.fraction(row);
        String number = String.valueOf(Math.round(f * (color.channels ? 255 : row == 0 ? 360 : 100)));
        fontRendererObj.drawString(label, x + 7, top + 2, PopupFrame.TEXT_SECONDARY);
        fontRendererObj
            .drawString(number, x + 169 - fontRendererObj.getStringWidth(number), top + 2, PopupFrame.TEXT_SECONDARY);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        Tessellator tess = Tessellator.instance;
        tess.startDrawingQuads();
        for (int i = 0; i < TRACK; i++) {
            tess.setColorOpaque_I(color.trackColor(row, i / (float) (TRACK - 1)));
            tess.addVertex(start + i, top + 9, 0);
            tess.addVertex(start + i + 1, top + 9, 0);
            tess.addVertex(start + i + 1, top + 3, 0);
            tess.addVertex(start + i, top + 3, 0);
        }
        tess.draw();
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        int knob = start + Math.round(f * (TRACK - 4));
        drawRect(knob, top, knob + 4, top + 12, 0xFF000000);
        drawRect(knob + 1, top + 1, knob + 3, top + 11, 0xFFFFFFFF);
    }

}
