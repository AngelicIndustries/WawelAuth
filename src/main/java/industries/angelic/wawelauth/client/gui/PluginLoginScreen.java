package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.util.Session;

import org.lwjgl.input.Keyboard;

import industries.angelic.angellib.util.GuiText;
import industries.angelic.wawelauth.client.auth.PluginAction;
import industries.angelic.wawelauth.client.auth.PluginPrompts;
import industries.angelic.wawelauth.client.gui.PopupFrame.ButtonStyle;

/** Manual sign-in for an existing plugin. The server owns all responses, including errors and session restoration. */
public final class PluginLoginScreen extends PluginPromptScreen {

    private static final int SUBMIT = 10;
    private static final int CANCEL = 11;
    private final ServerData server;
    private final String address;
    private final EntityClientPlayerMP player;
    private final NetHandlerPlayClient handler;
    private final Session session;
    private final boolean automatic;
    private final PluginPrompts prompts;
    private boolean awaitingReply;
    private PluginAction action;
    private String warning;
    private String status = "";
    private int warningY, statusY;
    private PopupSecretField secret;
    private PopupSecretField confirmation;
    private boolean closed;

    PluginLoginScreen(Minecraft mc, PluginPrompts prompts, PluginAction action, boolean automatic) {
        super(
            prompts.plugin().displayName,
            GuiText.tr(
                "wawelauth.gui.plugin_login.destination",
                mc.getSession()
                    .getUsername(),
                mc.func_147104_D().serverIP));
        this.prompts = prompts;
        this.action = action;
        this.automatic = automatic;
        server = mc.func_147104_D();
        address = server.serverIP;
        player = mc.thePlayer;
        handler = mc.getNetHandler();
        session = mc.getSession();
    }

    private boolean current() {
        return !closed && mc.currentScreen == this
            && mc.thePlayer == player
            && mc.getNetHandler() == handler
            && mc.getSession() == session
            && mc.func_147104_D() == server
            && address.equals(server.serverIP)
            && PluginLoginControls.current(mc, prompts);
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        boolean code = action == PluginAction.CODE;
        boolean register = action == PluginAction.REGISTER;
        warning = GuiText.tr(
            code ? "wawelauth.gui.plugin_login.warning_code" : "wawelauth.gui.plugin_login.warning",
            action.command(prompts.plugin()));
        int tabs = !code && prompts.canSwitchAction() ? ROW + GAP : 0;
        int fields = ROW + (register ? ROW + GAP : 0);
        int feedback = status.isEmpty() ? 0 : GAP + fontRendererObj.splitStringWidth(status, WIDTH);
        layout(tabs + fields + GAP + fontRendererObj.splitStringWidth(warning, WIDTH) + feedback + GAP);
        warningY = bodyY + tabs + fields + GAP;
        statusY = buttonsY - feedback;
        if (secret == null) {
            secret = new PopupSecretField(fontRendererObj);
            confirmation = new PopupSecretField(fontRendererObj);
            secret.setFocused(!automatic);
        }
        if (tabs > 0) {
            tab(PluginAction.LOGIN, false);
            tab(PluginAction.REGISTER, true);
        }
        secret.place(left, bodyY + tabs, WIDTH, code ? action.label : "wawelauth.gui.common.password", !code);
        if (register)
            confirmation.place(left, bodyY + tabs + ROW + GAP, WIDTH, "wawelauth.gui.plugin_login.confirm", true);
        halfButton(CANCEL, false, buttonsY, "gui.cancel", ButtonStyle.NORMAL);
        halfButton(
            SUBMIT,
            true,
            buttonsY,
            code ? "wawelauth.gui.plugin_login.send_code" : action.label,
            ButtonStyle.PRIMARY).enabled = !awaitingReply;
    }

    private void tab(PluginAction option, boolean right) {
        PopupFrame.Button button = halfButton(option.ordinal(), right, bodyY, option.label, ButtonStyle.NORMAL);
        button.selected = option == action;
        button.enabled = !awaitingReply && !button.selected;
    }

    @Override
    void drawBody(int x, int y) {
        secret.draw(mc, x, y);
        if (action == PluginAction.REGISTER) confirmation.draw(mc, x, y);
        fontRendererObj.drawSplitString(warning, left, warningY, WIDTH, PopupFrame.WARNING);
        if (!status.isEmpty()) fontRendererObj
            .drawSplitString(status, left, statusY, WIDTH, awaitingReply ? PopupFrame.TEXT_PRIMARY : PopupFrame.DANGER);
    }

    @Override
    public void updateScreen() {
        if (!current()) {
            if (mc.currentScreen == this) mc.displayGuiScreen(null);
            return;
        }
        if (prompts.canLogOut()) {
            mc.displayGuiScreen(null);
            return;
        }
        if (awaitingReply && action == PluginAction.LOGIN && prompts.suggestion() == PluginAction.CODE) {
            awaitingReply = false;
            select(PluginAction.CODE);
        }
        if (awaitingReply && !prompts.waiting(Minecraft.getSystemTime())) {
            String problem = prompts.errorKey();
            if (problem == null) {
                // Success or a custom response. Leave chat visible and never retry automatically.
                mc.displayGuiScreen(null);
                return;
            }
            prompts.clearSubmission();
            awaitingReply = false;
            status = GuiText.tr(problem);
            secret.setFocused(true);
            confirmation.setFocused(false);
            initGui();
        }
        secret.updateCursorCounter();
        confirmation.updateCursorCounter();
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        secret.mouseClicked(x, y, button);
        if (action == PluginAction.REGISTER) confirmation.mouseClicked(x, y, button);
        super.mouseClicked(x, y, button);
    }

    @Override
    protected void keyTyped(char c, int key) {
        if (key == Keyboard.KEY_ESCAPE) mc.displayGuiScreen(null);
        else if (awaitingReply) return;
        else if (key == Keyboard.KEY_TAB) {
            confirmation.setFocused(action == PluginAction.REGISTER && secret.isFocused());
            secret.setFocused(!confirmation.isFocused());
        } else if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
            if (!Keyboard.isRepeatEvent()) submit();
        } else {
            if (secret.isFocused()) secret.textboxKeyTyped(c, key);
            else if (confirmation.isFocused()) confirmation.textboxKeyTyped(c, key);
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == CANCEL) mc.displayGuiScreen(null);
        else if (awaitingReply) return;
        else if (button.id == SUBMIT) submit();
        else if (action != PluginAction.CODE && prompts.canSwitchAction()) {
            if (button.id == PluginAction.LOGIN.ordinal()) select(PluginAction.LOGIN);
            if (button.id == PluginAction.REGISTER.ordinal()) select(PluginAction.REGISTER);
        }
    }

    private void select(PluginAction next) {
        action = next;
        status = "";
        clear();
        secret.setFocused(true);
        confirmation.setFocused(false);
        initGui();
    }

    private void submit() {
        if (!current() || prompts.canLogOut() || (action == PluginAction.CODE && prompts.suggestion() != action))
            return;
        String problem = action.error(secret.value(), confirmation.value());
        if (problem != null) {
            status = GuiText.tr(problem);
            initGui();
            return;
        }
        String command = action.message(prompts.plugin(), secret.value(), confirmation.value());
        clear();
        awaitingReply = true;
        prompts.submitted(action, Minecraft.getSystemTime());
        status = GuiText.tr("wawelauth.gui.plugin_login.waiting");
        initGui();
        // Send only on explicit submission and leave the command out of local chat history.
        player.sendChatMessage(command);
    }

    private void clear() {
        secret.clear();
        confirmation.clear();
    }

    @Override
    public void onGuiClosed() {
        closed = true;
        prompts.clearSubmission();
        clear();
        Keyboard.enableRepeatEvents(false);
    }
}
