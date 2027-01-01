package industries.angelic.wawelauth.client.gui;

import industries.angelic.wawelauth.client.auth.LoginPlugin;
import industries.angelic.wawelauth.client.auth.PluginAction;
import industries.angelic.wawelauth.client.auth.PluginPrompts;
import industries.angelic.wawelauth.client.picker.ServerLoginBinding.Assistance;

/** Local UI hints for one play context. Only the server knows whether the player is authenticated. */
public class PluginSession {

    public enum Reply {
        WAIT,
        CLOSE,
        CODE,
        REJECTED
    }

    public final PluginPrompts prompts;
    private final boolean manual, limboTools;

    public PluginSession(long now, Assistance mode, boolean sameProxy) {
        if (mode == Assistance.OFF) throw new IllegalArgumentException("Plugin forms disabled");
        manual = mode == Assistance.AUTHME;
        LoginPlugin selected = switch (mode) {
            case AUTHME -> LoginPlugin.AUTHME;
            case LIMBOAUTH -> LoginPlugin.LIMBOAUTH;
            default -> null;
        };
        prompts = new PluginPrompts(now, selected);
        limboTools = mode == Assistance.LIMBOAUTH || (mode == Assistance.AUTO && sameProxy);
    }

    public boolean hasLimboTools() {
        return limboTools || prompts.completedLimboLogin();
    }

    public boolean canManage() {
        return hasLimboTools() && prompts.suggestion() == null;
    }

    public boolean hasForm() {
        return manual || prompts.canLogOut() || prompts.suggestion() != null;
    }

    public static Reply reply(PluginPrompts prompts, PluginAction action, long now) {
        if (prompts.canLogOut()) return Reply.CLOSE;
        if (action == PluginAction.LOGIN && prompts.suggestion() == PluginAction.CODE) return Reply.CODE;
        if (prompts.waiting(now)) return Reply.WAIT;
        return prompts.errorKey() == null ? Reply.CLOSE : Reply.REJECTED;
    }
}
