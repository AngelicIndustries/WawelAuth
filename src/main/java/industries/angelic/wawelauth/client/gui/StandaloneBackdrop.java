package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiSelectWorld;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** The visible surface behind a dialog. It never receives input or owns the return navigation. */
@SideOnly(Side.CLIENT)
final class StandaloneBackdrop {

    private static final int OFFSCREEN = -10000;
    private final GuiScreen parent;

    StandaloneBackdrop() {
        this(Minecraft.getMinecraft().currentScreen);
    }

    StandaloneBackdrop(GuiScreen screen) {
        // A replacement dialog inherits the original surface. Never retain a closed form or its inputs.
        if (screen instanceof VanillaFormScreen form) parent = form.backdrop().parent;
        else if (screen instanceof LegacyFormScreen form) parent = form.backdrop.parent;
        else if (screen instanceof StandaloneTextureScreen texture) parent = texture.backdrop().parent;
        else if (screen instanceof StandaloneAccountManagerScreen || screen instanceof VanillaAccountPickerScreen
            || screen instanceof GuiMainMenu
            || screen instanceof GuiMultiplayer
            || screen instanceof GuiSelectWorld) parent = screen;
        else parent = null;
    }

    void draw(GuiScreen current) {
        if (parent == null || parent == current) {
            PopupFrame.background(current);
            return;
        }
        if (parent.width != current.width || parent.height != current.height) {
            parent.setWorldAndResolution(Minecraft.getMinecraft(), current.width, current.height);
        }
        parent.drawScreen(OFFSCREEN, OFFSCREEN, 0f);
        if (parent instanceof StandaloneAccountManagerScreen || parent instanceof VanillaAccountPickerScreen)
            dim(current);
    }

    static void dim(GuiScreen screen) {
        Gui.drawRect(0, 0, screen.width, screen.height, 0x7E121212);
    }
}
