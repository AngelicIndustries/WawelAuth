package industries.angelic.wawelauth.forge1201.client;

import static net.minecraft.client.resources.language.I18n.get;

import industries.angelic.wawelauth.client.gui.PluginToolsPopup;
import industries.angelic.wawelauth.client.gui.PluginToolsPopup.Tool;
import industries.angelic.wawelauth.forge1201.client.PluginControls.Context;
import net.minecraft.Util;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.network.chat.Component;

final class PluginTools extends FormScreen implements PluginToolsPopup.Surface {
    private final Context context;
    private final Tool tool;
    private PluginToolsPopup popup;

    PluginTools(Context context, Tool tool) {
        super(get(tool.title));
        this.context = context;
        this.tool = tool;
    }

    @Override protected PluginToolsPopup form() {
        return popup = new PluginToolsPopup(this, tool, context.address, context.name, () -> {
            if (minecraft.screen == this) minecraft.setScreen(null);
        });
    }

    @Override public boolean current() {
        return minecraft.screen == this && context.current() && tool.available(context);
    }

    boolean receive(Context source, Component message) {
        return source == context && popup != null && popup.receive(PluginControls.literal(message, popup.enrolling()));
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public long now() { return Util.getMillis(); }
    @Override public boolean send(String command) { return context.send(command); }

    @Override public void disconnect() {
        minecraft.level.disconnect();
        minecraft.clearLevel();
        minecraft.setScreen(new JoinMultiplayerScreen(new TitleScreen()));
    }
}
