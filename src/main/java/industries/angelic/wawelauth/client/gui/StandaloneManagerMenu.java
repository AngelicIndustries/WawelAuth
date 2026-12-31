package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

/** Drawn over the existing manager. The caller owns the screen and all menu actions. */
final class StandaloneManagerMenu {

    private static final String MANAGER = "wawelauth.gui.account_manager.";
    private static final int ANCHOR_SIZE = 16;
    private static final int PAD = 2, ROW = 16, ICON = 12, LABEL = 4 + ICON + 5;
    private static final int DIVIDER = 5, SAVE_START = 3;
    private static final int HOVER = 0x26FFFFFF;

    private static final class Entry {

        final ResourceLocation icon;
        final String label;
        final Runnable action;

        Entry(String texture, String key, Runnable action) {
            icon = new ResourceLocation("wawelauth", "textures/gui/" + texture + ".png");
            label = GuiText.tr(key);
            this.action = action;
        }
    }

    private final Entry[] entries;
    private final Runnable close;
    private final int x, y, width, height;
    private int focus = -1, lastMouseX, lastMouseY;

    /** A null action leaves the corresponding entry visible and disabled. */
    StandaloneManagerMenu(int screenWidth, int screenHeight, GuiButton anchor, Runnable close, Runnable folder,
        Runnable config, Runnable capeCreator, Runnable saveSkin, Runnable saveCape) {
        this.close = close;
        entries = new Entry[] { new Entry("folder", MANAGER + "open_folder", folder),
            new Entry("gears-sodium", MANAGER + "config", config),
            new Entry("brush", "wawelauth.gui.cape_creator.open", capeCreator),
            new Entry("save", MANAGER + "save_skin", saveSkin), new Entry("save", MANAGER + "save_cape", saveCape) };
        FontRenderer font = Minecraft.getMinecraft().fontRenderer;
        int longest = 0;
        for (Entry entry : entries) longest = Math.max(longest, font.getStringWidth(entry.label));
        width = Math.min(screenWidth, LABEL + longest + 10);
        height = 2 * PAD + entries.length * ROW + DIVIDER;
        x = Math.max(0, Math.min(anchor.xPosition, screenWidth - width));
        int below = anchor.yPosition + ANCHOR_SIZE + 1;
        y = below + height <= screenHeight ? below : Math.max(0, anchor.yPosition - 1 - height);
    }

    private int top(int index) {
        return y + PAD + index * ROW + (index >= SAVE_START ? DIVIDER : 0);
    }

    private int hit(int mouseX, int mouseY) {
        if (mouseX < x + PAD || mouseX >= x + width - PAD) return -1;
        for (int i = 0; i < entries.length; ++i) {
            if (mouseY >= top(i) && mouseY < top(i) + ROW) return i;
        }
        return -1;
    }

    void draw(int mouseX, int mouseY) {
        if (lastMouseX != mouseX || lastMouseY != mouseY) focus = -1;
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        int selected = focus >= 0 ? focus : hit(mouseX, mouseY);
        Minecraft mc = Minecraft.getMinecraft();
        FontRenderer font = mc.fontRenderer;
        PopupFrame.draw(x, y, width, height);
        int line = y + PAD + ROW * SAVE_START + DIVIDER / 2;
        Gui.drawRect(x + PAD + 2, line, x + width - PAD - 2, line + 1, 0x40FFFFFF);
        for (int i = 0; i < entries.length; ++i) {
            Entry entry = entries[i];
            boolean enabled = entry.action != null;
            int top = top(i);
            if (enabled && i == selected) Gui.drawRect(x + PAD, top, x + width - PAD, top + ROW, HOVER);
            int iconX = x + PAD + 4;
            int iconY = top + (ROW - ICON) / 2;
            mc.getTextureManager()
                .bindTexture(entry.icon);
            GL11.glColor4f(224 / 255f, 224 / 255f, 224 / 255f, 1f);
            Gui.func_146110_a(iconX, iconY, 0, 0, ICON, ICON, ICON, ICON);
            if (!enabled) Gui.drawRect(iconX, iconY, iconX + ICON, iconY + ICON, 0x99000000);
            font.drawString(
                GuiText.ellipsizeToPixelWidth(entry.label, width - LABEL - PAD * 2),
                x + PAD + LABEL,
                top + (ROW - font.FONT_HEIGHT) / 2 + 1,
                enabled ? PopupFrame.TEXT_PRIMARY : PopupFrame.TEXT_SECONDARY);
        }
        GL11.glColor4f(1f, 1f, 1f, 1f);
    }

    private void select(int index) {
        if (index < 0 || entries[index].action == null) return;
        close.run();
        entries[index].action.run();
    }

    void mouseClicked(int mouseX, int mouseY, int button) {
        if (mouseX < x || mouseX >= x + width || mouseY < y || mouseY >= y + height) close.run();
        else if (button == 0) select(hit(mouseX, mouseY));
    }

    void keyTyped(int key) {
        if (key == Keyboard.KEY_ESCAPE) close.run();
        else if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) select(focus);
        else if (key == Keyboard.KEY_UP || key == Keyboard.KEY_DOWN) {
            int step = key == Keyboard.KEY_UP ? -1 : 1;
            int index = focus < 0 && step < 0 ? 0 : focus;
            for (int i = 0; i < entries.length; ++i) {
                index = Math.floorMod(index + step, entries.length);
                if (entries[index].action != null) {
                    focus = index;
                    break;
                }
            }
        }
    }
}
