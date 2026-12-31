package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

/** Drawn over the existing manager. The caller owns the screen and all menu actions. */
final class StandaloneManagerMenu extends ManagerMenu {

    StandaloneManagerMenu(int screenWidth, int screenHeight, GuiButton anchor, Runnable close, Runnable folder,
        Runnable config, Runnable capeCreator, Runnable saveSkin, Runnable saveCape) {
        super(
            screenWidth,
            screenHeight,
            anchor.xPosition,
            anchor.yPosition,
            Minecraft.getMinecraft().fontRenderer::getStringWidth,
            close,
            folder,
            config,
            capeCreator,
            saveSkin,
            saveCape);
    }

    void draw(int mouseX, int mouseY) {
        int selected = selected(mouseX, mouseY);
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
                .bindTexture(new ResourceLocation("wawelauth", entry.icon));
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

    void keyTyped(int key) {
        if (key == Keyboard.KEY_ESCAPE) close.run();
        else if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) enter();
        else if (key == Keyboard.KEY_UP || key == Keyboard.KEY_DOWN) move(key == Keyboard.KEY_UP ? -1 : 1);
    }
}
