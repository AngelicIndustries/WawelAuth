package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.util.List;

import industries.angelic.wawelauth.client.auth.LoginPlugin;
import industries.angelic.wawelauth.client.auth.PluginAction;
import industries.angelic.wawelauth.client.auth.PluginPrompts;

/** One foreground prompt. Only explicit submission can send a command or start a reconnect. */
public final class PluginLoginPopup extends PluginPopup<PluginLoginPopup.Surface> {

    public interface Surface extends PluginPopup.Surface {

        void reconnect(String password);
    }

    /** A replacement screen needs only the two unfinished registration fields. */
    public static final class Draft {

        private final String first, second;

        private Draft(Field first, Field second) {
            this.first = first.value();
            this.second = second.value();
        }
    }

    private static final String KEY = "wawelauth.gui.plugin_login.";
    private final LoginPlugin plugin;
    private PluginPrompts prompts;
    private PluginAction action;
    private final Field password, confirmation, code;
    private boolean waiting, restored;
    private String status = "";
    private List<String> warning, feedback;
    private int warningY;

    public PluginLoginPopup(Surface surface, String subject, PluginPrompts prompts, PluginAction action,
        boolean automatic, Runnable cancel) {
        this(surface, subject, prompts.plugin(), cancel);
        this.prompts = prompts;
        this.action = action;
        if (!automatic) focus(input());
    }

    public PluginLoginPopup(Surface surface, String subject, LoginPlugin plugin, Draft draft, Runnable cancel) {
        this(surface, subject, plugin, cancel);
        action = PluginAction.REGISTER;
        password.set(draft.first);
        confirmation.set(draft.second);
    }

    private PluginLoginPopup(Surface surface, String subject, LoginPlugin plugin, Runnable cancel) {
        super(plugin.displayName, surface, subject, cancel);
        this.plugin = plugin;
        password = host.editor(COMMON + "password", 256, Kind.PASSWORD);
        confirmation = host.editor(KEY + "confirm", 256, Kind.PASSWORD);
        code = host.editor(PluginAction.CODE.label, 6, Kind.MASKED);
    }

    private Field input() {
        return action == PluginAction.CODE ? code : password;
    }

    @Override
    public boolean editing() {
        return !disposed && !waiting;
    }

    // A prompt can appear during play. Don't capture movement keys before the player chooses a field.
    @Override
    Field defaultFocus() {
        return null;
    }

    @Override
    public boolean cycleEditors() {
        return action == PluginAction.REGISTER;
    }

    private boolean tabs() {
        return prompts != null && action != PluginAction.CODE && prompts.canSwitchAction();
    }

    @Override
    void layoutBody(int w) {
        boolean register = action == PluginAction.REGISTER;
        boolean factor = action == PluginAction.CODE;
        warning = host.wrap(
            prompts == null ? tr(KEY + "disconnected")
                : tr(KEY + (factor ? "warning_code" : "warning"), action.command(plugin)),
            w);
        feedback = lines(status, w);
        int rows = 1 + (register ? 1 : 0) + (tabs() ? 1 : 0);
        int messages = block(warning) + block(feedback);
        frame(w, HEADER + rows * STEP + messages + CONTROL_HEIGHT);
        int y = top + HEADER;
        if (tabs()) {
            tab(y, 0, PluginAction.LOGIN);
            tab(y, 1, PluginAction.REGISTER);
            y += STEP;
        }
        placeAt(input(), y, inner);
        if (register) placeAt(confirmation, y + STEP, inner);
        warningY = top + HEADER + rows * STEP;
        String submit = prompts == null ? KEY + "reconnect" : factor ? KEY + "send_code" : action.label;
        actionAt(bottom - CONTROL_HEIGHT, 0, 2, "gui.cancel", Style.NORMAL, this::close);
        actionAt(bottom - CONTROL_HEIGHT, 1, 2, submit, Style.PRIMARY, editing() ? this::submit : null);
    }

    private void tab(int y, int column, PluginAction option) {
        actionAt(
            y,
            column,
            2,
            option.label,
            option == action ? Style.PRIMARY : Style.NORMAL,
            waiting ? null : () -> { if (editing() && tabs() && action != option) select(option); });
    }

    @Override
    public void draw(Canvas canvas) {
        super.draw(canvas);
        drawLines(canvas, warning, left, warningY, inner, WARNING);
        int color = restored ? THEME_LIGHTER : waiting ? TEXT_SECONDARY : DANGER;
        drawLines(canvas, feedback, left, warningY + block(warning), inner, color);
    }

    private void select(PluginAction next) {
        clear();
        action = next;
        waiting = restored = false;
        status = "";
        focus(input());
        update();
    }

    /** Legacy keeps this screen alive. Modern transfers the draft to a new disconnected screen. */
    public Draft interrupt() {
        if (!editing() || prompts == null
            || action != PluginAction.REGISTER
            || prompts.suggestion() != action
            || (password.value()
                .isEmpty()
                && confirmation.value()
                    .isEmpty()))
            return null;
        prompts.clearSubmission();
        prompts = null;
        password.mask();
        confirmation.mask();
        restored = false;
        status = "";
        update();
        return new Draft(password, confirmation);
    }

    public void restoreRegistration(String value) {
        if (!editing() || prompts == null || action != PluginAction.REGISTER || prompts.suggestion() != action) return;
        password.set(value);
        confirmation.set(value);
        restored = true;
        status = tr(KEY + "ready");
        update();
    }

    @Override
    public void edited() {
        if ((restored || prompts == null) && !status.isEmpty()) {
            restored = false;
            status = "";
            update();
        }
    }

    @Override
    public void submit() {
        if (!editing() || !surface.current()) return;
        if (prompts != null && (prompts.canLogOut() || (action == PluginAction.CODE && prompts.suggestion() != action)))
            return;
        String value = input().value(), confirm = confirmation.value();
        String problem = action.error(value, confirm);
        restored = false;
        if (problem != null) {
            status = tr(problem);
            update();
            return;
        }
        if (prompts == null) {
            surface.reconnect(value);
            return;
        }
        clear();
        if (surface.send(action.message(plugin, value, confirm))) {
            waiting = true;
            prompts.submitted(action, surface.now());
            status = tr(KEY + "waiting");
        } else {
            status = tr(KEY + "refused");
            focus(input());
        }
        update();
    }

    @Override
    public void tick() {
        if (disposed || prompts == null) return;
        if (!surface.current() || prompts.canLogOut()) {
            close();
            return;
        }
        if (!waiting) return;
        switch (PluginSession.reply(prompts, action, surface.now())) {
            case CLOSE:
                close();
                break;
            case CODE:
                select(PluginAction.CODE);
                break;
            case REJECTED:
                status = tr(prompts.errorKey());
                prompts.clearSubmission();
                waiting = false;
                focus(input());
                update();
                break;
            case WAIT:
                break;
        }
    }

    private void clear() {
        password.clear();
        confirmation.clear();
        code.clear();
    }

    @Override
    void detach() {
        if (prompts != null) prompts.clearSubmission();
        clear();
    }
}
