package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.PopupPalette.*;
import static net.minecraft.client.resources.language.I18n.get;

import com.google.zxing.common.BitMatrix;
import industries.angelic.wawelauth.client.auth.LimboAuthSetup;
import industries.angelic.wawelauth.client.auth.LimboAuthSetup.Action;
import industries.angelic.wawelauth.client.gui.AuthenticatorQr;
import industries.angelic.wawelauth.forge1201.client.PluginControls.Context;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

final class PluginTools extends AccountPopup {
    private static final String LIMBO = "wawelauth.gui.limbo.", LOGIN = "wawelauth.gui.plugin_login.";
    private static final String FACTOR = "wawelauth.gui.factor.";
    private static final int PAGE_SIZE = 16;
    enum Tool { AUTHME_LOGOUT, LIMBO_LOGOUT, FACTOR }
    private enum Page { MENU, FORM, KEY, CODES, RESULT }

    private final Context context;
    private final boolean authMe;
    private final LimboAuthSetup setup = new LimboAuthSetup();
    private Page page;
    private Action action;
    private EditBox input;
    private Checkbox disconnect;
    private Button copy;
    private String note = "", status = "";
    private int textY, afterText, offset, copyTicks, qrSize;
    private BitMatrix qr;
    private boolean awaiting;

    PluginTools(Context context, Tool tool) {
        super(null, get(switch (tool) {
            case AUTHME_LOGOUT -> "wawelauth.gui.authme.logout_prompt";
            case LIMBO_LOGOUT -> LIMBO + "logout_title";
            case FACTOR -> LIMBO + "factor_title";
        }));
        this.context = context;
        authMe = tool == Tool.AUTHME_LOGOUT;
        boolean logout = tool != Tool.FACTOR;
        page = logout ? Page.FORM : Page.MENU;
        if (logout) action = Action.LOGOUT;
    }

    private boolean current() {
        return context.current() && (authMe ? context.prompts.canLogOut() : context.canManage());
    }

    boolean receive(Context source, Component message) {
        return source == context && awaiting && current()
            && setup.receive(PluginControls.literal(message, action == Action.ENABLE), Util.getMillis());
    }

    @Override public boolean isPauseScreen() { return false; }

    private int lines(String text) {
        return text.isEmpty() ? 0 : font.split(Component.literal(text), inner).size() * font.lineHeight + FORM_GAP;
    }

    @Override protected void init() {
        frame(80);
        int half = (inner - FORM_GAP) / 2, right = left + half + FORM_GAP;
        copy = null;
        note = switch (page) {
            case MENU -> "";
            case FORM -> authMe ? "" : get(LIMBO + switch (action) {
                case ENABLE -> "enable";
                case DISABLE -> "disable";
                case LOGOUT -> "logout_prompt";
            });
            case KEY -> get(LIMBO + (qr == null ? "manual" : "scan"));
            case CODES -> get(LIMBO + "save");
            case RESULT -> get(LIMBO + setup.result());
        };
        int base = 32 + lines(note) + lines(status) + CONTROL_HEIGHT;
        qrSize = qr == null ? 0 : Math.min(108, height - 2 * FORM_PADDING - base - 24);
        if (qr != null && qrSize < qr.getWidth()) qrSize = 0;
        frame(base + switch (page) {
            case MENU -> 24;
            case FORM -> authMe ? 0 : 24;
            case KEY -> qrSize + 24;
            case CODES -> 8 * 12 + FORM_GAP;
            case RESULT -> 0;
        });
        int body = top + 32, footer = bottom - CONTROL_HEIGHT;
        textY = body + (page == Page.FORM && action.requiresInput() ? 24 : 0);
        afterText = textY + lines(note);
        switch (page) {
            case MENU -> {
                button(left, body, half, get(LIMBO + "setup_label"), true, () -> form(Action.ENABLE));
                button(right, body, half, "§c" + get(LIMBO + "disable_label"), false, () -> form(Action.DISABLE));
                button(left, footer, inner, get("gui.done"), false, this::onClose);
            }
            case FORM -> {
                if (action.requiresInput()) {
                    input = action == Action.ENABLE ? passwordField(body, "wawelauth.gui.common.password", value(input))
                        : inputField(body, LOGIN + "code", value(input), 6, true);
                    input.active = !awaiting;
                    input.setEditable(!awaiting);
                    if (!awaiting) setInitialFocus(input);
                } else if (!authMe) {
                    disconnect = addRenderableWidget(new Checkbox(left, afterText, inner, 20,
                        Component.translatable(LIMBO + "disconnect"), disconnect == null || disconnect.selected()));
                    disconnect.active = !awaiting;
                }
                button(left, footer, half, get("gui.cancel"), false, this::onClose).active = !awaiting;
                String label = switch (action) {
                    case LOGOUT -> LOGIN + "logout";
                    case ENABLE -> FACTOR + "enable";
                    case DISABLE -> FACTOR + "disable";
                };
                button(right, footer, half, (action == Action.ENABLE ? "" : "§c") + get(label), action == Action.ENABLE, this::submit).active = !awaiting;
            }
            case KEY, CODES -> {
                copy = button(left, footer, half, copyLabel(), false, () -> {
                    minecraft.keyboardHandler.setClipboard(page == Page.KEY ? setup.key() : String.join("\n", setup.recovery()));
                    copy.setMessage(Component.translatable("wawelauth.gui.common.copied"));
                    copyTicks = 40;
                });
                String next = page == Page.KEY ? setup.recovery() == null ? "gui.done" : LIMBO + "codes"
                    : offset + PAGE_SIZE < setup.recovery().length ? LIMBO + "next" : FACTOR + "save";
                button(right, footer, half, get(next), true, () -> {
                    if (page == Page.CODES) offset += PAGE_SIZE;
                    if (setup.recovery() == null || offset >= setup.recovery().length) minecraft.setScreen(null);
                    else show(Page.CODES);
                });
            }
            case RESULT -> button(left, footer, inner, get("gui.done"), true, this::onClose);
        }
    }

    private String copyLabel() { return get(FACTOR + (page == Page.KEY ? "copy_key" : "copy_codes")); }

    private void show(Page next) {
        if (input != null) input.setValue("");
        input = null;
        page = next;
        status = "";
        copyTicks = 0;
        rebuildWidgets();
    }

    private void form(Action next) {
        action = next;
        show(Page.FORM);
    }

    private void submit() {
        if (page != Page.FORM || minecraft.screen != this || !current() || awaiting) return;
        String problem = action.error(value(input));
        if (problem != null) {
            status = get(problem);
        } else if (!context.send(authMe ? "/logout" : action.message(value(input)))) {
            status = get(LOGIN + "refused");
        } else if (authMe) {
            minecraft.setScreen(null);
            return;
        } else {
            if (input != null) input.setValue("");
            awaiting = true;
            setup.submitted(action, Util.getMillis());
            status = get(LOGIN + "waiting");
        }
        rebuildWidgets();
    }

    @Override public boolean shouldCloseOnEsc() { return !awaiting && page != Page.KEY && page != Page.CODES; }

    @Override public void onClose() {
        if (page == Page.FORM && action != Action.LOGOUT) show(Page.MENU);
        else super.onClose();
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (input != null && getFocused() == input && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            submit();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public void tick() {
        if (!current()) {
            minecraft.setScreen(null);
            return;
        }
        if (copyTicks > 0 && --copyTicks == 0 && copy != null) copy.setMessage(Component.literal(copyLabel()));
        if (!awaiting) return;
        setup.expire(Util.getMillis());
        if (setup.waiting()) return;
        awaiting = false;
        if (setup.key() != null) {
            try {
                qr = AuthenticatorQr.forServer(context.address, context.name, setup.key());
            } catch (Exception ignored) {
                // The key is also available for manual entry.
            }
            show(Page.KEY);
            return;
        }
        switch (setup.result()) {
            case "wrong_password", "wrong_code", "wait_retry" -> {
                status = get(LOGIN + setup.result());
                rebuildWidgets();
            }
            case "logged_out" -> {
                if (disconnect.selected()) {
                    minecraft.level.disconnect();
                    minecraft.clearLevel();
                    minecraft.setScreen(new JoinMultiplayerScreen(new TitleScreen()));
                } else show(Page.RESULT);
            }
            default -> show(Page.RESULT);
        }
    }

    @Override public void removed() {
        if (input != null) input.setValue("");
        setup.clear();
        qr = null;
    }

    @Override protected void content(GuiGraphics g) {
        small(g, context.subject, left, top + 15, inner, TEXT_SECONDARY);
        if (input != null) field(g, input, inner);
        g.drawWordWrap(font, Component.literal(note), left, textY, inner, page == Page.FORM ? WARNING : TEXT_PRIMARY);
        if (!status.isEmpty()) g.drawWordWrap(font, Component.literal(status), left,
            bottom - CONTROL_HEIGHT - lines(status), inner, awaiting ? TEXT_SECONDARY : DANGER);
        if (page == Page.KEY) {
            if (qrSize > 0) AuthenticatorQr.drawQr(g::fill, qr, width / 2, afterText + qrSize / 2, qrSize);
            g.drawCenteredString(font, setup.key(), width / 2, afterText + qrSize + FORM_GAP, TEXT_PRIMARY);
        } else if (page == Page.CODES) {
            for (int i = 0; i < PAGE_SIZE && offset + i < setup.recovery().length; i++)
                g.drawCenteredString(font, setup.recovery()[offset + i], left + (i % 2 * 2 + 1) * inner / 4,
                    afterText + i / 2 * 12, TEXT_PRIMARY);
        }
    }
}
