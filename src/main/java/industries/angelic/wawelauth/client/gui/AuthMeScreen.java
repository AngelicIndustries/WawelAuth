package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.util.Session;

import org.lwjgl.input.Keyboard;

import industries.angelic.angellib.util.GuiText;
import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.auth.AuthMeAction;
import industries.angelic.wawelauth.client.auth.AuthMePrompts;

/** Manual sign-in for an existing plugin. AuthMe owns all responses, including errors and session restoration. */
public final class AuthMeScreen extends VanillaFormScreen {

    private static final int FORM_HEIGHT = 212;
    private static final int PADDING = 8;
    private static final int SUBMIT = 10;
    private static final int CANCEL = 11;
    private final ServerData server;
    private final String address;
    private final EntityClientPlayerMP player;
    private final NetHandlerPlayClient handler;
    private final Session session;
    private final boolean automatic;
    private final AuthMePrompts prompts;
    private boolean awaitingReply;
    private AuthMeAction action;
    private VanillaSecretField secret;
    private VanillaSecretField confirmation;
    private boolean closed;

    AuthMeScreen(Minecraft mc, AuthMePrompts prompts, AuthMeAction action, boolean automatic) {
        super("AuthMe");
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
            && AuthMeControls.enabled(mc);
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        layout(FORM_HEIGHT);
        if (secret == null) {
            secret = new VanillaSecretField(fontRendererObj);
            confirmation = new VanillaSecretField(fontRendererObj);
            secret.setFocused(!automatic);
        }
        position(secret, top + 76, formWidth);
        position(confirmation, top + 113, formWidth);
        buttonList.clear();
        int half = (formWidth - 4) / 2;
        if (action != AuthMeAction.CODE) {
            tab(AuthMeAction.LOGIN, left, half);
            tab(AuthMeAction.REGISTER, left + half + 4, half);
        }
        button(
            SUBMIT,
            left,
            top + 192,
            half,
            GuiText.tr(
                action == AuthMeAction.CODE ? "wawelauth.gui.authme.send_code"
                    : action.label)).enabled = !awaitingReply;
        button(CANCEL, left + half + 4, top + 192, half, GuiText.tr("gui.cancel"));
    }

    private void tab(AuthMeAction option, int x, int size) {
        button(option.ordinal(), x, top + 36, size, GuiText.tr(option.label)).enabled = !awaitingReply
            && option != action;
    }

    @Override
    public void drawScreen(int x, int y, float ticks) {
        drawDefaultBackground();
        PopupFrame.draw(left - PADDING, top - PADDING, formWidth + 2 * PADDING, FORM_HEIGHT + 2 * PADDING);
        drawHeading("wawelauth.gui.authme.title", formWidth);
        String destination = GuiText.tr("wawelauth.gui.authme.destination", session.getUsername(), address);
        drawCenteredString(
            fontRendererObj,
            GuiText.ellipsizeToPixelWidth(destination, formWidth),
            width / 2,
            top + 16,
            0xAAAAAA);
        drawString(
            fontRendererObj,
            GuiText.tr(action == AuthMeAction.CODE ? "wawelauth.gui.authme.code" : "wawelauth.gui.common.password"),
            left,
            top + 64,
            0xFFFFFF);
        secret.drawTextBox();
        if (action == AuthMeAction.REGISTER) {
            drawString(fontRendererObj, GuiText.tr("wawelauth.gui.authme.confirm"), left, top + 101, 0xFFFFFF);
            confirmation.drawTextBox();
        }
        String warning = GuiText.tr(
            action == AuthMeAction.CODE ? "wawelauth.gui.authme.warning_code" : "wawelauth.gui.authme.warning",
            action.command);
        fontRendererObj.drawSplitString(warning, left, top + 141, formWidth, 0xFFAA00);
        super.drawScreen(x, y, ticks);
        drawStatus(189, 2, true, x, y);
        if (fontRendererObj.getStringWidth(destination) > formWidth && y >= top + 14 && y < top + 28) drawHoveringText(
            fontRendererObj.listFormattedStringToWidth(destination, width / 2 - 16),
            x,
            y,
            fontRendererObj);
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
        if (awaitingReply && action == AuthMeAction.LOGIN && prompts.suggestion() == AuthMeAction.CODE) {
            awaitingReply = false;
            select(AuthMeAction.CODE);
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
            message(problem, Tone.ERROR);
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
        if (action == AuthMeAction.REGISTER) confirmation.mouseClicked(x, y, button);
        super.mouseClicked(x, y, button);
    }

    @Override
    protected void keyTyped(char c, int key) {
        if (key == Keyboard.KEY_ESCAPE) mc.displayGuiScreen(null);
        else if (awaitingReply) return;
        else if (key == Keyboard.KEY_TAB) {
            confirmation.setFocused(action == AuthMeAction.REGISTER && secret.isFocused());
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
        else if (action != AuthMeAction.CODE) {
            if (button.id == AuthMeAction.LOGIN.ordinal()) select(AuthMeAction.LOGIN);
            if (button.id == AuthMeAction.REGISTER.ordinal()) select(AuthMeAction.REGISTER);
        }
    }

    private void select(AuthMeAction next) {
        action = next;
        status = "";
        clear();
        secret.setFocused(true);
        confirmation.setFocused(false);
        initGui();
    }

    private void submit() {
        if (!current() || prompts.canLogOut() || (action == AuthMeAction.CODE && prompts.suggestion() != action))
            return;
        String problem = action.error(secret.value(), confirmation.value());
        if (problem != null) {
            message(problem, Tone.ERROR);
            return;
        }
        String command = action.message(secret.value(), confirmation.value());
        clear();
        awaitingReply = true;
        prompts.submitted(action, Minecraft.getSystemTime());
        message("wawelauth.gui.authme.waiting", Tone.PROGRESS);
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

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
