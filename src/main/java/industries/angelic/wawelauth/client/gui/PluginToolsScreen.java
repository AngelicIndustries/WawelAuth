package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.util.IChatComponent;

import industries.angelic.wawelauth.client.gui.PluginLoginControls.Hints;
import industries.angelic.wawelauth.client.gui.PluginToolsPopup.Tool;

/** Legacy play connection for the pause-menu plugin tools. */
final class PluginToolsScreen extends LegacyFormScreen implements PluginToolsPopup.Surface {

    private final Hints hints;
    private final Tool tool;
    private PluginToolsPopup popup;

    PluginToolsScreen(Hints hints, Tool tool) {
        this.hints = hints;
        this.tool = tool;
    }

    @Override
    protected PluginToolsPopup form() {
        return popup = new PluginToolsPopup(
            this,
            tool,
            hints.address,
            hints.session.getUsername(),
            () -> { if (mc.currentScreen == this) mc.displayGuiScreen(null); });
    }

    @Override
    public boolean current() {
        return mc.currentScreen == this && PluginLoginControls.current(mc) == hints && tool.available(hints);
    }

    boolean receive(Hints source, IChatComponent message) {
        return source == hints && popup != null
            && popup.receive(
                popup.enrolling() ? PluginLoginControls.setupText(message) : PluginLoginControls.promptText(message));
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public long now() {
        return Minecraft.getSystemTime();
    }

    @Override
    public boolean send(String command) {
        mc.thePlayer.sendChatMessage(command);
        return true;
    }

    @Override
    public void disconnect() {
        mc.theWorld.sendQuittingDisconnectingPacket();
        mc.loadWorld(null);
        mc.displayGuiScreen(new GuiMultiplayer(new GuiMainMenu()));
    }
}
