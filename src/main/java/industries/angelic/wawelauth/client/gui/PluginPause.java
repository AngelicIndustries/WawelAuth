package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

import industries.angelic.wawelauth.client.auth.LoginPlugin;
import industries.angelic.wawelauth.client.gui.PluginToolsPopup.Tool;

/** Pause controls in display order. Recheck availability on click as chat can change the active prompt. */
public enum PluginPause {

    LOGIN(AccountActionIcon.LOGIN, null),
    AUTHME_LOGOUT(AccountActionIcon.REMOVE, Tool.AUTHME_LOGOUT),
    LIMBO_FACTOR(AccountActionIcon.FINGERPRINT, Tool.FACTOR),
    LIMBO_LOGOUT(AccountActionIcon.REMOVE, Tool.LIMBO_LOGOUT);

    public final AccountActionIcon icon;
    public final Tool tool;

    PluginPause(AccountActionIcon icon, Tool tool) {
        this.icon = icon;
        this.tool = tool;
    }

    public static List<PluginPause> buttons(PluginSession session) {
        List<PluginPause> buttons = new ArrayList<>();
        for (PluginPause button : values()) {
            if (button.available(session)) buttons.add(button);
        }
        return buttons;
    }

    public boolean available(PluginSession session) {
        return tool == null ? session.hasForm() && !session.prompts.canLogOut() : tool.available(session);
    }

    public String label(PluginSession session) {
        return switch (this) {
            case LOGIN -> session.prompts.plugin().displayName;
            case AUTHME_LOGOUT -> tr("wawelauth.gui.plugin_login.logout_button", LoginPlugin.AUTHME.displayName);
            case LIMBO_LOGOUT -> tr("wawelauth.gui.plugin_login.logout_button", LoginPlugin.LIMBOAUTH.displayName);
            case LIMBO_FACTOR -> tr(Tool.FACTOR.title);
        };
    }

    public static void tooltip(GuiFill canvas, int count, int width, int height, BiConsumer<Integer, Integer> text) {
        int x = AccountActionIcon.pauseLeft(count);
        int y = AccountActionIcon.PAUSE_TOP + (AccountActionIcon.PAUSE_SIZE - height) / 2;
        canvas.fill(x, y - 4, x + width + 10, y + height + 4, PopupPalette.BORDER);
        canvas.fill(x + 1, y - 3, x + width + 9, y + height + 3, PopupPalette.SURFACE);
        text.accept(x + 5, y);
    }
}
