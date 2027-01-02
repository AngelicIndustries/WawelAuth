package industries.angelic.wawelauth.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.gui.GuiScreen;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.client.gui.AccountNavigator;
import industries.angelic.wawelauth.client.gui.ServerLink;
import industries.angelic.wawelauth.client.gui.StandaloneServerDropScreen;

/** File drops go to the texture editor. Server URIs must be confirmed from a menu. */
@SideOnly(Side.CLIENT)
public final class WindowDropHandler {

    private WindowDropHandler() {}

    public static void register() {
        if (!Loader.isModLoaded("lwjgl3ify")) return;
        try {
            Class.forName("org.lwjgl.sdl.SDL_EventFilterI", false, WindowDropHandler.class.getClassLoader());
            SdlDropEvents.register();
        } catch (ClassNotFoundException | LinkageError ignored) {
            // LWJGL 2 and older releases of lwjgl3ify do not have SDL3 drop events.
        }
    }

    static void begin() {
        if (!isOnServerAddScreen()) return;
        Minecraft mc = Minecraft.getMinecraft();
        mc.displayGuiScreen(new StandaloneServerDropScreen(mc.currentScreen));
    }

    static void pulse() {
        if (Minecraft.getMinecraft().currentScreen instanceof StandaloneServerDropScreen drop) drop.pulse();
    }

    static void complete(String text, String file) {
        if (!(Minecraft.getMinecraft().currentScreen instanceof StandaloneServerDropScreen drop)) {
            if (file != null) AccountNavigator.dropTexture(new java.io.File(file));
            else if (text != null) AccountNavigator.dropTexture(null);
            return;
        }
        drop.offer(ServerLink.parse(text));
    }

    private static boolean isOnServerAddScreen() {
        GuiScreen screen = Minecraft.getMinecraft().currentScreen;
        return screen instanceof GuiMainMenu || screen instanceof GuiMultiplayer;
    }
}
