package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.PopupPalette.*;
import static net.minecraft.client.resources.language.I18n.get;

import java.util.Objects;
import java.util.UUID;

import industries.angelic.wawelauth.client.auth.LoginPlugin;
import industries.angelic.wawelauth.client.auth.PluginAction;
import industries.angelic.wawelauth.client.gui.PluginSession;
import industries.angelic.wawelauth.forge1201.client.PluginControls.Context;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** One foreground form. A reconnect never sends a command or restores a login or second factor. */
final class PluginForm extends AccountPopup {
    private static final String KEY = "wawelauth.gui.plugin_login.";
    private static final int STEP = CONTROL_HEIGHT + FORM_GAP;
    private final Context context;
    private final Destination destination;
    private final String subject;
    private PluginAction action;
    private EditBox secret, confirm;
    private String first, second;
    private boolean focus, waiting, restored;
    private String status = "", warning;
    private int warningY, feedbackY;

    private static final class Destination {
        final ServerData server;
        final String address, name;
        final UUID profile;
        final ServerBinding binding;
        final UUID launcher;
        final LoginPlugin plugin;

        Destination(Context context) {
            server = context.server;
            address = context.address;
            name = context.name;
            profile = context.listener.getLocalGameProfile().getId();
            binding = ((ServerBinding.Entry) server).wawelauth$getBinding();
            launcher = binding == null ? net.minecraft.client.Minecraft.getInstance().getUser().getProfileId() : null;
            plugin = context.prompts.plugin();
        }

        boolean unchanged() {
            return address.equals(server.ip) && !ClientAccounts.missing(server)
                && (binding != null || Objects.equals(launcher, net.minecraft.client.Minecraft.getInstance().getUser().getProfileId()))
                && Objects.equals(binding, ((ServerBinding.Entry) server).wawelauth$getBinding());
        }

        boolean matches(Context live) {
            return live != null && live.server == server && unchanged() && name.equals(live.name)
                && profile.equals(live.listener.getLocalGameProfile().getId());
        }
    }

    // No world, listener or player references survive disconnect.
    static final class Interrupted {
        final Destination destination;
        final String first, second;
        Interrupted(PluginForm form) {
            destination = form.destination;
            first = value(form.secret);
            second = value(form.confirm);
        }
    }

    static final class Retry {
        final long until = Util.getMillis() + 30_000;
        final ServerData server;
        private final Destination destination;
        private final String password;
        private Context connection;
        private boolean terrain;

        Retry(Destination destination, String password) {
            this.destination = destination;
            server = destination.server;
            this.password = password;
        }

        boolean advance(Screen screen) {
            // Minecraft.setLevel opens a progress screen just before Forge fires LoggingIn.
            if (screen instanceof ProgressScreen) return connection == null;
            if (screen == null) return true;
            if (terrain || !(screen instanceof ReceivingLevelScreen)) return false;
            terrain = true;
            return true;
        }

        boolean joined(Context live) {
            if (connection != null || !destination.matches(live)) return false;
            connection = live;
            return true;
        }

        String restore(Context live, PluginAction action) {
            return terrain && connection == live && destination.matches(live) && destination.plugin == live.prompts.plugin()
                && action == PluginAction.REGISTER ? password : null;
        }
    }

    PluginForm(Context context, PluginAction action, boolean automatic, String draft) {
        super(null, context.prompts.plugin().displayName);
        this.context = context;
        this.action = action;
        destination = new Destination(context);
        subject = context.subject;
        focus = !automatic;
        if (draft != null) {
            first = second = draft;
            restored = true;
            status = get(KEY + "ready");
        }
    }

    PluginForm(Interrupted draft, DisconnectedScreen reason) {
        super(reason, draft.destination.plugin.displayName);
        context = null;
        destination = draft.destination;
        subject = get(KEY + "destination", destination.name, destination.address);
        action = PluginAction.REGISTER;
        first = draft.first;
        second = draft.second;
    }

    Interrupted interrupt(Context owner) {
        if (owner != context || waiting || action != PluginAction.REGISTER || owner.prompts.suggestion() != action
            || !destination.unchanged() || (value(secret).isEmpty() && value(confirm).isEmpty())) return null;
        return new Interrupted(this);
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        boolean code = action == PluginAction.CODE;
        boolean register = action == PluginAction.REGISTER;
        boolean tabs = context != null && !code && context.prompts.canSwitchAction();
        warning = context == null ? get(KEY + "disconnected")
            : get(KEY + (code ? "warning_code" : "warning"), action.command(destination.plugin));
        int w = Math.min(240, width - 4 * FORM_PADDING);
        int warningHeight = font.split(Component.literal(warning), w).size() * font.lineHeight;
        int feedbackHeight = status.isEmpty() ? 0 : FORM_GAP + font.split(Component.literal(status), w).size() * font.lineHeight;
        frame(32 + STEP * (1 + (tabs ? 1 : 0) + (register ? 1 : 0)) + warningHeight + feedbackHeight + STEP);
        int half = (inner - FORM_GAP) / 2, right = left + half + FORM_GAP, y = top + 32;
        if (tabs) {
            tab(PluginAction.LOGIN, left, y, half);
            tab(PluginAction.REGISTER, right, y, half);
            y += STEP;
        }
        String input = first == null ? value(secret) : first;
        secret = code ? inputField(y, action.label, input, 6, true)
            : passwordField(y, "wawelauth.gui.common.password", input);
        confirm = register ? passwordField(y + STEP, KEY + "confirm", second == null ? value(confirm) : second) : null;
        first = second = null;
        for (var box : new EditBox[]{secret, confirm}) {
            if (box == null) continue;
            box.active = !waiting;
            box.setEditable(!waiting);
        }
        if (focus && !waiting) setInitialFocus(secret);
        warningY = y + (register ? 2 : 1) * STEP;
        feedbackY = warningY + warningHeight + FORM_GAP;
        button(left, bottom - CONTROL_HEIGHT, half, get("gui.cancel"), false, this::onClose);
        button(right, bottom - CONTROL_HEIGHT, half, get(context == null ? KEY + "reconnect"
            : code ? KEY + "send_code" : action.label), true, this::submit).active = !waiting;
    }

    private void tab(PluginAction next, int x, int y, int w) {
        button(x, y, w, get(next.label), next == action, () -> {
            if (!waiting && next != action) select(next);
        }).active = !waiting;
    }

    private void select(PluginAction next) {
        clearFields();
        action = next;
        status = "";
        focus = true;
        restored = waiting = false;
        rebuildWidgets();
    }

    private void submit() {
        if (waiting || minecraft.screen != this) return;
        if (context != null && (!context.current() || !context.hasForm() || context.prompts.canLogOut()
            || (action == PluginAction.CODE && context.prompts.suggestion() != action))) return;
        String input = value(secret), confirmation = value(confirm);
        String problem = action.error(input, confirmation);
        restored = false;
        if (problem != null) {
            status = get(problem);
            focus = true;
            rebuildWidgets();
            return;
        }
        if (context == null) {
            if (destination.unchanged()) PluginControls.reconnect(new Retry(destination, input));
            else onClose();
            return;
        }
        clearFields();
        if (!context.send(action.message(destination.plugin, input, confirmation))) {
            status = get(KEY + "refused");
        } else {
            waiting = true;
            context.prompts.submitted(action, Util.getMillis());
            status = get(KEY + "waiting");
        }
        rebuildWidgets();
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (getFocused() instanceof EditBox) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                submit();
                return true;
            }
            if (key == GLFW.GLFW_KEY_TAB && confirm != null) {
                setFocused(getFocused() == secret ? confirm : secret);
                return true;
            }
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public void tick() {
        if (context == null || minecraft.screen != this) return;
        if (!context.current() || !context.hasForm() || context.prompts.canLogOut()) {
            // Keep an interrupted registration available until Forge posts LoggingOut.
            if (context.listener.getConnection().isConnected()) onClose();
            return;
        }
        if (!waiting) return;
        switch (PluginSession.reply(context.prompts, action, Util.getMillis())) {
            case CLOSE -> onClose();
            case CODE -> select(PluginAction.CODE);
            case REJECTED -> {
                status = get(context.prompts.errorKey());
                context.prompts.clearSubmission();
                waiting = false;
                focus = true;
                rebuildWidgets();
            }
            case WAIT -> {}
        }
    }

    private void clearFields() {
        if (secret != null) secret.setValue("");
        if (confirm != null) confirm.setValue("");
        first = second = null;
    }

    @Override public void removed() {
        clearFields();
        if (context != null) context.prompts.clearSubmission();
    }

    @Override protected void content(GuiGraphics g) {
        small(g, subject, left, top + 15, inner, TEXT_SECONDARY);
        field(g, secret);
        if (confirm != null) field(g, confirm);
        g.drawWordWrap(font, Component.literal(warning), left, warningY, inner, WARNING);
        if (!status.isEmpty()) g.drawWordWrap(font, Component.literal(status), left, feedbackY, inner,
            restored ? THEME_LIGHTER : waiting ? TEXT_SECONDARY : DANGER);
    }
}
