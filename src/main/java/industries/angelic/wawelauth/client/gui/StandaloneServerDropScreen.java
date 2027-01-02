package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.multiplayer.ServerData;

import org.lwjgl.input.Keyboard;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.client.ClipboardHelper;
import industries.angelic.wawelauth.wawelclient.ServerBindingPersistence;

@SideOnly(Side.CLIENT)
public final class StandaloneServerDropScreen extends LegacyPopupScreen {

    private final GuiScreen parent;
    private ServerDropPopup popup;

    public StandaloneServerDropScreen(GuiScreen parent) {
        this.parent = parent;
    }

    @Override
    protected ServerDropPopup createView() {
        return popup = new ServerDropPopup(
            this,
            fontRendererObj::getStringWidth,
            link -> ServerBindingPersistence.addServer(new ServerData(link.name, link.address)),
            () -> mc.displayGuiScreen(new GuiMultiplayer(parent instanceof GuiMainMenu ? parent : new GuiMainMenu())),
            () -> mc.displayGuiScreen(parent));
    }

    public void pulse() {
        popup.pulse();
    }

    public void offer(ServerLink link) {
        popup.offer(link);
    }

    public void confirm(String name, String address) {
        offer(ServerLink.of(name, address));
    }

    public static void paste(GuiScreen screen, int key) {
        if (key != Keyboard.KEY_V || !isCtrlKeyDown() || isShiftKeyDown()) return;
        ServerLink link = ServerLink.parse(ClipboardHelper.readFromClipboard());
        if (link == null) return;
        if (screen instanceof StandaloneServerDropScreen drop) drop.offer(link);
        else {
            StandaloneServerDropScreen next = new StandaloneServerDropScreen(screen);
            Minecraft game = Minecraft.getMinecraft();
            game.displayGuiScreen(next);
            if (game.currentScreen == next) next.offer(link);
        }
    }

    @Override
    protected void keyTyped(char typed, int key) {
        if (popup.hint()) paste(this, key);
        super.keyTyped(typed, key);
    }
}
