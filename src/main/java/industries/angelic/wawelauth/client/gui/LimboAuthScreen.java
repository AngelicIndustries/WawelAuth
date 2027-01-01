package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.util.IChatComponent;

import org.lwjgl.input.Keyboard;

import com.google.zxing.common.BitMatrix;

import industries.angelic.wawelauth.client.ClipboardHelper;
import industries.angelic.wawelauth.client.auth.LimboAuthSetup;
import industries.angelic.wawelauth.client.auth.LimboAuthSetup.Action;
import industries.angelic.wawelauth.client.gui.PluginLoginControls.Hints;
import industries.angelic.wawelauth.client.gui.PopupFrame.ButtonStyle;

/** User-initiated proxy controls. Enrollment material belongs only to this opening of the dialog. */
final class LimboAuthScreen extends PluginPromptScreen {

    private enum Page {
        MENU,
        FORM,
        KEY,
        CODES,
        DONE
    }

    private static final int ENABLE = 1, DISABLE = 2, DISCONNECT = 3, BACK = 4, SUBMIT = 10, COPY = 11, NEXT = 12;
    private static final String PREFIX = "wawelauth.gui.limbo.";
    private static final String LOGOUT_LABEL = "wawelauth.gui.plugin_login.logout";
    private static final String FACTOR = "wawelauth.gui.factor.";
    private static final int QR = 108;
    private static final int PER_PAGE = 16;

    private final Hints hints;
    private final LimboAuthSetup setup = new LimboAuthSetup();
    private final String address, username;
    private Page page = Page.MENU;
    private Action action;
    private PopupSecretField input;
    private BitMatrix qr;
    private String description = "", status = "";
    private int textY, statusY, offset, copyTicks;
    private GuiButton copy;
    private boolean awaiting, disconnectAfterwards;

    LimboAuthScreen(Minecraft mc, Hints hints, boolean logout) {
        super(
            GuiText.tr(PREFIX + (logout ? "logout_title" : "factor_title")),
            GuiText.tr(
                "wawelauth.gui.plugin_login.destination",
                mc.getSession()
                    .getUsername(),
                mc.func_147104_D().serverIP));
        this.hints = hints;
        if (logout) {
            action = Action.LOGOUT;
            page = Page.FORM;
            disconnectAfterwards = true;
        }
        address = mc.func_147104_D().serverIP;
        username = mc.getSession()
            .getUsername();
    }

    private boolean current() {
        return mc.currentScreen == this && PluginLoginControls.canManage(mc, hints);
    }

    boolean receive(Hints source, IChatComponent message) {
        return source == hints && awaiting
            && current()
            && setup.receive(
                action == Action.ENABLE ? PluginLoginControls.setupText(message)
                    : PluginLoginControls.promptText(message),
                Minecraft.getSystemTime());
    }

    private final class DisconnectCheckbox extends GuiButton {

        DisconnectCheckbox(int x, int y) {
            super(DISCONNECT, x, y, WIDTH, ROW, GuiText.tr(PREFIX + "disconnect"));
            enabled = !awaiting;
        }

        @Override
        public void drawButton(Minecraft mc, int mouseX, int mouseY) {
            field_146123_n = mousePressed(mc, mouseX, mouseY);
            if (field_146123_n)
                drawRect(xPosition, yPosition, xPosition + width, yPosition + height, PopupFrame.BUTTON_HOVER);
            int x = xPosition + 4, y = yPosition + (height - 9) / 2;
            int color = !enabled ? PopupFrame.TEXT_DISABLED
                : field_146123_n ? PopupFrame.TEXT_PRIMARY : PopupFrame.TEXT_BUTTON_IDLE;
            drawRect(x, y, x + 9, y + 9, color);
            drawRect(x + 1, y + 1, x + 8, y + 8, PopupFrame.SURFACE);
            if (disconnectAfterwards) drawRect(x + 2, y + 2, x + 7, y + 7, enabled ? PopupFrame.accent() : color);
            mc.fontRenderer.drawString(displayString, x + 14, y + 1, color);
        }
    }

    private void full(int id, int y, String key, ButtonStyle style) {
        buttonList.add(new PopupFrame.Button(id, left, y, WIDTH, GuiText.tr(key), style));
    }

    private int messageHeight(String text) {
        return text.isEmpty() ? 0 : fontRendererObj.splitStringWidth(text, WIDTH) + GAP;
    }

    private String copyLabel() {
        return FACTOR + (page == Page.KEY ? "copy_key" : "copy_codes");
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        if (input == null) input = new PopupSecretField(fontRendererObj);
        copy = null;
        copyTicks = 0;
        switch (page) {
            case MENU:
                layout(ROW + GAP);
                halfButton(ENABLE, false, bodyY, PREFIX + "setup_label", ButtonStyle.PRIMARY);
                halfButton(DISABLE, true, bodyY, PREFIX + "disable_label", ButtonStyle.DANGER);
                full(BACK, buttonsY, "gui.done", ButtonStyle.NORMAL);
                break;
            case FORM:
                boolean password = action == Action.ENABLE;
                boolean field = action.requiresInput();
                description = GuiText.tr(PREFIX + switch (action) {
                    case ENABLE -> "enable";
                    case DISABLE -> "disable";
                    case LOGOUT -> "logout_prompt";
                });
                int feedback = messageHeight(status);
                layout(ROW + GAP + messageHeight(description) + feedback);
                if (field) input.place(
                    left,
                    bodyY,
                    WIDTH,
                    password ? "wawelauth.gui.common.password" : "wawelauth.gui.plugin_login.code",
                    password);
                else buttonList.add(new DisconnectCheckbox(left, bodyY + messageHeight(description)));
                textY = bodyY + (field ? ROW + GAP : 0);
                statusY = buttonsY - feedback;
                halfButton(BACK, false, buttonsY, "gui.cancel", ButtonStyle.NORMAL).enabled = !awaiting;
                halfButton(SUBMIT, true, buttonsY, switch (action) {
                    case ENABLE -> FACTOR + "enable";
                    case DISABLE -> FACTOR + "disable";
                    case LOGOUT -> LOGOUT_LABEL;
                },
                    action == Action.DISABLE || action == Action.LOGOUT ? ButtonStyle.DANGER
                        : ButtonStyle.PRIMARY).enabled = !awaiting;
                break;
            case KEY:
                description = GuiText.tr(PREFIX + (qr == null ? "manual" : "scan"));
                layout(QR + GAP);
                copy = halfButton(COPY, false, buttonsY, copyLabel(), ButtonStyle.NORMAL);
                halfButton(
                    NEXT,
                    true,
                    buttonsY,
                    setup.recovery() == null ? "gui.done" : PREFIX + "codes",
                    ButtonStyle.PRIMARY);
                break;
            case CODES:
                description = GuiText.tr(PREFIX + "save");
                layout(messageHeight(description) + 8 * 12 + GAP);
                textY = bodyY + messageHeight(description);
                copy = halfButton(COPY, false, buttonsY, copyLabel(), ButtonStyle.NORMAL);
                halfButton(
                    NEXT,
                    true,
                    buttonsY,
                    offset + PER_PAGE < setup.recovery().length ? PREFIX + "next" : FACTOR + "save",
                    ButtonStyle.PRIMARY);
                break;
            case DONE:
                layout(messageHeight(description));
                full(BACK, buttonsY, "gui.done", ButtonStyle.PRIMARY);
                break;
        }
    }

    @Override
    void drawBody(int x, int y) {
        switch (page) {
            case FORM:
                if (action.requiresInput()) input.draw(mc, x, y);
                fontRendererObj.drawSplitString(description, left, textY, WIDTH, PopupFrame.WARNING);
                if (!status.isEmpty()) fontRendererObj.drawSplitString(
                    status,
                    left,
                    statusY,
                    WIDTH,
                    awaiting ? PopupFrame.TEXT_PRIMARY : PopupFrame.DANGER);
                break;
            case KEY:
                AuthenticatorQr.drawQr(Gui::drawRect, qr, left + QR / 2, bodyY + QR / 2, QR);
                int details = left + QR + GAP;
                fontRendererObj
                    .drawSplitString(description, details, bodyY + GAP, WIDTH - QR - GAP, PopupFrame.TEXT_PRIMARY);
                for (int i = 0; i < 4; i++) {
                    int start = i * 8;
                    String line = setup.key()
                        .substring(start, start + 4) + " "
                        + setup.key()
                            .substring(start + 4, start + 8);
                    fontRendererObj.drawString(line, details, bodyY + QR - 48 + i * 11, PopupFrame.THEME_LIGHTER);
                }
                break;
            case CODES:
                fontRendererObj.drawSplitString(description, left, bodyY, WIDTH, PopupFrame.TEXT_PRIMARY);
                String[] codes = setup.recovery();
                for (int i = 0; i < PER_PAGE && offset + i < codes.length; i++) fontRendererObj.drawString(
                    codes[offset + i],
                    left + (i % 2) * (WIDTH / 2),
                    textY + (i / 2) * 12,
                    PopupFrame.THEME_LIGHTER);
                break;
            case DONE:
                fontRendererObj.drawSplitString(description, left, bodyY, WIDTH, PopupFrame.TEXT_PRIMARY);
                break;
            default:
                break;
        }
    }

    private void back() {
        if (page == Page.FORM && action != Action.LOGOUT) show(Page.MENU);
        else if (page != Page.KEY && page != Page.CODES) mc.displayGuiScreen(null);
    }

    private void show(Page next) {
        page = next;
        input.clear();
        input.setFocused(page == Page.FORM && action.requiresInput());
        status = "";
        initGui();
    }

    private void submit() {
        if (page != Page.FORM || awaiting || !current()) return;
        String problem = action.error(input.value());
        if (problem != null) {
            status = GuiText.tr(problem);
            initGui();
            return;
        }
        String command = action.message(input.value());
        input.clear();
        input.setFocused(false);
        setup.submitted(action, Minecraft.getSystemTime());
        awaiting = true;
        status = GuiText.tr("wawelauth.gui.plugin_login.waiting");
        initGui();
        mc.thePlayer.sendChatMessage(command);
    }

    @Override
    public void updateScreen() {
        if (!current()) {
            if (mc.currentScreen == this) mc.displayGuiScreen(null);
            return;
        }
        input.updateCursorCounter();
        if (copyTicks > 0 && --copyTicks == 0) copy.displayString = GuiText.tr(copyLabel());
        if (!awaiting) return;
        setup.expire(Minecraft.getSystemTime());
        if (setup.waiting()) return;
        awaiting = false;
        if (setup.key() != null) {
            try {
                qr = AuthenticatorQr.forServer(address, username, setup.key());
            } catch (Exception ignored) {
                // The manual key remains available. Never log the payload.
            }
            show(Page.KEY);
            return;
        }
        if (disconnectAfterwards && "logged_out".equals(setup.result())) {
            mc.theWorld.sendQuittingDisconnectingPacket();
            mc.loadWorld(null);
            mc.displayGuiScreen(new GuiMultiplayer(new GuiMainMenu()));
            return;
        }
        switch (setup.result()) {
            case "wrong_password":
            case "wrong_code":
            case "wait_retry":
                status = GuiText.tr("wawelauth.gui.plugin_login." + setup.result());
                input.setFocused(action.requiresInput());
                initGui();
                break;
            default:
                description = GuiText.tr(PREFIX + setup.result());
                show(Page.DONE);
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (awaiting || !current()) return;
        switch (button.id) {
            case ENABLE:
            case DISABLE:
                action = button.id == ENABLE ? Action.ENABLE : Action.DISABLE;
                show(Page.FORM);
                break;
            case DISCONNECT:
                disconnectAfterwards = !disconnectAfterwards;
                break;
            case SUBMIT:
                submit();
                break;
            case BACK:
                back();
                break;
            case COPY:
                boolean copied = ClipboardHelper
                    .tryCopyToClipboard(page == Page.KEY ? setup.key() : String.join("\n", setup.recovery()));
                copy.displayString = GuiText.tr(copied ? "wawelauth.gui.common.copied" : FACTOR + "copy_failed");
                copyTicks = 40;
                break;
            case NEXT:
                if (page == Page.CODES) offset += PER_PAGE;
                if (setup.recovery() == null || offset >= setup.recovery().length) mc.displayGuiScreen(null);
                else show(Page.CODES);
                break;
        }
    }

    @Override
    protected void keyTyped(char c, int key) {
        if (awaiting) return;
        if (key == Keyboard.KEY_ESCAPE) {
            back();
        } else if (page == Page.FORM && action.requiresInput()) {
            if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
                if (!Keyboard.isRepeatEvent()) submit();
            } else input.textboxKeyTyped(c, key);
        }
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (!awaiting && page == Page.FORM && action.requiresInput()) input.mouseClicked(x, y, button);
        super.mouseClicked(x, y, button);
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        if (input != null) input.clear();
        qr = null;
        setup.clear();
    }
}
