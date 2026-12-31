package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.CapeColor.*;
import static industries.angelic.wawelauth.client.gui.PopupPalette.*;
import static net.minecraft.client.resources.language.I18n.get;

import java.util.Locale;
import java.util.function.IntConsumer;

import industries.angelic.wawelauth.client.gui.CapeColor;
import industries.angelic.wawelauth.client.gui.CapeEditor;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

final class ColorScreen extends AccountPopup {
    private final CapeScreen creator;
    private final IntConsumer picked;
    private final CapeColor color = new CapeColor();
    private boolean returning;
    private int x, y, dragging = -1;
    private EditBox hex;
    private Button done;

    ColorScreen(CapeScreen creator, int initial, IntConsumer picked) {
        super(creator, get(CapeEditor.KEY + "color"));
        this.creator = creator;
        this.picked = picked;
        color.setRgb(initial);
    }

    @Override protected void init() {
        if (creator.width != width || creator.height != height) creator.resize(minecraft, width, height);
        x = (width - WIDTH) / 2;
        y = (height - HEIGHT) / 2;
        dragging = -1;
        button(x + 99, y + 7, 34, 14, "HSV", !color.channels, () -> channels(false));
        button(x + 135, y + 7, 34, 14, "RGB", color.channels, () -> channels(true));
        button(x + 7, y + 101, 64, 16, get("gui.cancel"), false, this::onClose);
        done = button(x + 105, y + 101, 64, 16, get("gui.done"), true, this::accept);
        String value = hex == null ? formatted() : hex.getValue();
        hex = addRenderableWidget(new EditBox(font, x + 35, y + 30, 94, 14, Component.literal("Hex")));
        hex.setBordered(false);
        hex.setMaxLength(8);
        hex.setValue(value);
        done.active = parseHex(value) != null;
        hex.setResponder(raw -> {
            Integer parsed = parseHex(raw);
            done.active = parsed != null;
            if (parsed != null && parsed != color.rgb) color.setRgb(parsed);
        });
    }

    private void channels(boolean rgb) {
        color.channels = rgb;
        rebuildWidgets();
    }

    private String formatted() { return String.format(Locale.ROOT, "#%06X", color.rgb); }

    private void accept() {
        if (done.active) {
            picked.accept(color.rgb);
            onClose();
        }
    }

    @Override public void onClose() {
        returning = true;
        super.onClose();
    }

    @Override public void removed() {
        if (!returning) creator.release();
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (key != GLFW.GLFW_KEY_ENTER && key != GLFW.GLFW_KEY_KP_ENTER) return super.keyPressed(key, scan, modifiers);
        accept();
        return true;
    }

    private void slide(double mx) {
        color.slide(dragging, (int) mx - x - 23);
        hex.setValue(formatted());
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        int dy = (int) my - y - 47;
        dragging = -1;
        if (button == 0 && mx >= x + 21 && mx < x + 21 + TRACK && dy >= 0 && dy < 44 && dy % 16 < 12) {
            dragging = dy / 16;
            slide(mx);
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (dragging < 0) return super.mouseDragged(mx, my, button, dx, dy);
        slide(mx);
        return true;
    }

    @Override public boolean mouseReleased(double mx, double my, int button) {
        dragging = -1;
        return super.mouseReleased(mx, my, button);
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

    @Override protected void drawPanel(GuiGraphics g, float tick) {
        g.fill(0, 0, width, height, 0x80000000);
        g.fill(x, y, x + WIDTH, y + HEIGHT, SURFACE);
        g.renderOutline(x, y, WIDTH, HEIGHT, BORDER);
        g.drawString(font, font.plainSubstrByWidth(title.getString(), 88), x + 7, y + 10, THEME_LIGHTER);
    }

    @Override protected void content(GuiGraphics g) {
        g.drawString(font, "Hex", x + 7, y + 30, TEXT_SECONDARY);
        g.fill(x + 31, y + 27, x + 133, y + 41, FIELD);
        g.fill(x + 31, y + 40, x + 133, y + 41, done.active ? 0xff94e4d3 : DANGER);
        g.fill(x + 139, y + 27, x + 169, y + 41, 0xff000000 | color.rgb);
        for (int row = 0; row < 3; row++) {
            int start = x + 21, t = y + 47 + row * 16;
            float f = color.fraction(row);
            String label = (color.channels ? "RGB" : "HSV").substring(row, row + 1);
            String number = String.valueOf(Math.round(f * (color.channels ? 255 : row == 0 ? 360 : 100)));
            g.drawString(font, label, x + 7, t + 2, TEXT_SECONDARY, false);
            g.drawString(font, number, x + 169 - font.width(number), t + 2, TEXT_SECONDARY, false);
            for (int i = 0; i < TRACK; i++)
                g.fill(start + i, t + 3, start + i + 1, t + 9, 0xff000000 | color.trackColor(row, i / (float) (TRACK - 1)));
            int knob = start + Math.round(f * (TRACK - 4));
            g.fill(knob, t, knob + 4, t + 12, 0xff000000);
            g.fill(knob + 1, t + 1, knob + 3, t + 11, TEXT_PRIMARY);
        }
    }
}
