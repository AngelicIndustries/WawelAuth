package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;

import org.lwjgl.input.Keyboard;

import industries.angelic.wawelauth.client.ClipboardHelper;
import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.gui.FactorFlow.Stage;
import industries.angelic.wawelauth.client.gui.PopupFrame.ButtonStyle;
import industries.angelic.wawelauth.wawelclient.FactorClient;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;

/** One opening, including resizes. Only an explicit copy click exports enrollment material. */
final class FactorScreen extends VanillaFormScreen {

    private final FactorFlow flow;
    private final String profile;
    private final Runnable back;
    private VanillaSecretField password, code;
    private GuiButton submit, close, copy;
    private int copyFeedbackTicks, contentY, qrSize;
    private String explanation;

    FactorScreen(ClientAccount account, FactorClient service, Runnable back) {
        super(account.getProviderName());
        this.back = back;
        this.profile = account.getProfileName();
        flow = new FactorFlow(service);
    }

    private static String label(String suffix) {
        return GuiText.tr("wawelauth.gui.factor." + suffix);
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        if (password == null) {
            password = new VanillaSecretField(
                fontRendererObj,
                GuiText.tr("wawelauth.gui.credentials.current_password"));
            code = new VanillaSecretField(fontRendererObj);
            feedback();
        }
        arrange();
    }

    @Override
    void arrange() {
        Stage stage = flow.stage();
        explanation = stage == Stage.CHECK ? "" : label(stage.explanation);
        int header = explanation.isEmpty() ? 0 : textHeight(explanation);
        int body = header + flow.fieldHeight();
        qrSize = flow.qrSize(maxBodyHeight(label("title"), 1) - body - GAP);
        if (qrSize > 0) body += qrSize + GAP;
        popup(label("title"), profile + " @ " + flow.issuer(), body, 1);
        contentY = bodyY + header + GAP;
        submit = close = copy = null;
        if (stage == Stage.RECOVERY) {
            copy = action(2, 0, 2, 0, "wawelauth.gui.factor.copy_codes", ButtonStyle.NORMAL);
            submit = action(0, 1, 2, 0, "wawelauth.gui.factor.save", ButtonStyle.PRIMARY);
        } else {
            int count = flow.usesPassword() || flow.usesCode() ? 2 : 1;
            close = action(1, 0, count, 0, "wawelauth.gui.common.close", ButtonStyle.NORMAL);
            if (flow.usesPassword()) {
                password.place(left, contentY, formWidth);
                if (stage == Stage.ON) {
                    code.hint(label("code"));
                    code.place(left, contentY + STEP, formWidth);
                    submit = action(0, 1, 2, 0, "wawelauth.gui.factor.disable", ButtonStyle.DANGER);
                } else submit = action(0, 1, 2, 0, "wawelauth.gui.factor.enable", ButtonStyle.PRIMARY);
            } else if (stage == Stage.VERIFY) {
                int half = (formWidth - GAP) / 2;
                int y = keyY() + LINE + GAP;
                code.hint(GuiText.tr("wawelauth.gui.plugin_login.code"));
                code.place(left, y, half);
                copy = button(2, left + half + GAP, y, formWidth - half - GAP, label("copy_key"));
                submit = action(0, 1, 2, 0, "wawelauth.gui.factor.confirm", ButtonStyle.PRIMARY);
            }
        }
        buttons();
    }

    private int keyY() {
        return qrSize == 0 ? contentY : contentY + qrSize + GAP;
    }

    private void buttons() {
        if (submit != null)
            submit.enabled = flow.stage() == Stage.RECOVERY || flow.canSubmit(password.value(), code.value());
        if (close != null) close.enabled = flow.canClose();
        if (copy != null) {
            copy.enabled = !flow.busy();
            if (copyFeedbackTicks == 0)
                copy.displayString = label(flow.stage() == Stage.VERIFY ? "copy_key" : "copy_codes");
        }
    }

    private void feedback() {
        text(flow.busy() ? label("wait") : flow.error(), flow.busy() ? Tone.PROGRESS : Tone.ERROR);
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (!button.visible || !button.enabled) return;
        if (button == copy) {
            boolean copied = ClipboardHelper.tryCopyToClipboard(flow.copyValue());
            copy.displayString = copied ? GuiText.tr("wawelauth.gui.common.copied") : label("copy_failed");
            copyFeedbackTicks = 40;
            if (flow.stage() == Stage.VERIFY) code.setFocused(true);
        } else if (button == close || (button == submit && flow.stage() == Stage.RECOVERY)) {
            back.run();
        } else if (button == submit) {
            flow.submit(password.value(), code.value());
            password.clear();
            code.clear();
            feedback();
        }
    }

    @Override
    protected void keyTyped(char character, int keyCode) {
        buttons();
        if (keyCode == Keyboard.KEY_ESCAPE && close != null && close.enabled) actionPerformed(close);
        else if (flow.busy() || flow.stage() == Stage.RECOVERY) return;
        else if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
            if (submit != null && submit.enabled) actionPerformed(submit);
        } else if (keyCode == Keyboard.KEY_TAB && flow.stage() == Stage.ON) {
            code.setFocused(password.isFocused());
            password.setFocused(!code.isFocused());
        } else if (flow.usesPassword() && password.isFocused()) password.textboxKeyTyped(character, keyCode);
        else if (flow.usesCode()) code.textboxKeyTyped(character, keyCode);
    }

    @Override
    protected void mouseClicked(int x, int y, int mouseButton) {
        buttons();
        if (!flow.busy()) {
            if (flow.usesPassword()) password.mouseClicked(x, y, mouseButton);
            if (flow.usesCode()) code.mouseClicked(x, y, mouseButton);
        }
        super.mouseClicked(x, y, mouseButton);
    }

    @Override
    public void updateScreen() {
        if (flow.tick()) {
            feedback();
            copyFeedbackTicks = 0;
            password.setFocused(flow.usesPassword());
            code.setFocused(flow.stage() == Stage.VERIFY);
            code.setMaxStringLength(flow.stage() == Stage.VERIFY ? 6 : 22);
            arrange();
        }
        if (copyFeedbackTicks > 0) copyFeedbackTicks--;
        password.updateCursorCounter();
        code.updateCursorCounter();
    }

    private void centered(String text, int y) {
        int x = (width - fontRendererObj.getStringWidth(text)) / 2;
        fontRendererObj.drawString(text, x, y, PopupFrame.TEXT_PRIMARY);
    }

    @Override
    public void drawScreen(int x, int y, float ticks) {
        background();
        if (!explanation.isEmpty()) paragraph(explanation, bodyY, PopupFrame.TEXT_PRIMARY);
        if (flow.usesPassword()) password.draw(x, y);
        if (flow.usesCode()) code.draw(x, y);
        if (flow.stage() == Stage.VERIFY) {
            if (qrSize > 0) flow.drawQr(Gui::drawRect, width / 2, contentY + qrSize / 2, qrSize);
            centered(flow.key(), keyY());
        } else if (flow.stage() == Stage.RECOVERY) {
            for (int i = 0; i < flow.codeCount(); i++)
                centered(flow.recoveryCode(i), contentY + i * FactorFlow.CODE_ROW);
        }
        buttons();
        super.drawScreen(x, y, ticks);
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        password.clear();
        code.clear();
        flow.close();
    }
}
