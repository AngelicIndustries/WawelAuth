package industries.angelic.wawelauth.client.gui;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiTextField;

import org.lwjgl.input.Keyboard;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.angellib.util.GuiText;
import industries.angelic.wawelauth.client.ClipboardHelper;
import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.auth.RegistrationFlow;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;

@SideOnly(Side.CLIENT)
final class VanillaRegistrationScreen extends VanillaFormScreen {

    private static final int REGISTER = 0;
    private static final int CANCEL = 1;
    private static final int PASSWORD = 2;
    private static final int CONFIRM = 3;
    private static final int PASTE = 4;

    private final RegistrationFlow flow;
    private final BooleanSupplier current;
    private final Consumer<String> result;
    private final String inviteLabel;
    private GuiTextField username, invite;
    private VanillaSecretField password, confirm;
    private GuiTextField[] fields;
    private GuiButton submit, showPassword, showConfirm, paste;

    VanillaRegistrationScreen(String provider, AccountActions actions, RegistrationFlow.Service service,
        BooleanSupplier current, Consumer<String> result) {
        super(provider);
        this.current = current;
        this.result = result;
        inviteLabel = actions.requiresInvite() ? "wawelauth.gui.register.hint.invite_required"
            : "wawelauth.gui.register.hint.invite_token";
        flow = new RegistrationFlow(
            provider,
            actions,
            service,
            task -> mc.func_152344_a(task),
            this,
            ignored -> result.accept(
                username.getText()
                    .trim()));
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        buttonList.clear();
        if (fields == null) {
            username = new GuiTextField(fontRendererObj, 0, 0, 0, 20);
            username.setMaxStringLength(64);
            username.setFocused(true);
            password = new VanillaSecretField(fontRendererObj);
            confirm = new VanillaSecretField(fontRendererObj);
            invite = new GuiTextField(fontRendererObj, 0, 0, 0, 20);
            invite.setMaxStringLength(128);
            fields = new GuiTextField[] { username, password, confirm, invite };
        }
        layout(224);
        position(username, top + 30, formWidth);
        position(password, top + 70, formWidth - 60);
        position(confirm, top + 110, formWidth - 60);
        position(invite, top + 150, formWidth - 60);
        int right = left + formWidth - 56;
        showPassword = button(PASSWORD, right, password.yPosition, 56, "");
        showConfirm = button(CONFIRM, right, confirm.yPosition, 56, "");
        paste = button(PASTE, right, invite.yPosition, 56, GuiText.tr("wawelauth.gui.common.paste"));
        int half = (formWidth - 4) / 2;
        submit = button(REGISTER, left, top + 204, half, GuiText.tr("wawelauth.gui.common.register"));
        button(CANCEL, left + formWidth - half, top + 204, half, GuiText.tr("gui.cancel"));
        updateButtons();
    }

    private void updateButtons() {
        submit.enabled = showPassword.enabled = showConfirm.enabled = paste.enabled = flow.ready();
        showPassword.displayString = GuiText
            .tr(password.revealed() ? "wawelauth.gui.login.hide" : "wawelauth.gui.login.show");
        showConfirm.displayString = GuiText
            .tr(confirm.revealed() ? "wawelauth.gui.login.hide" : "wawelauth.gui.login.show");
    }

    @Override
    public void updateScreen() {
        for (GuiTextField field : fields) field.updateCursorCounter();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float ticks) {
        heading("wawelauth.gui.register.title");
        drawField(username, "wawelauth.gui.common.username");
        drawField(password, "wawelauth.gui.common.password");
        drawField(confirm, "wawelauth.gui.register.hint.confirm_password");
        drawField(invite, inviteLabel);
        updateButtons();
        super.drawScreen(mouseX, mouseY, ticks);
        drawStatus(178, 2, false, mouseX, mouseY);
    }

    private void drawField(GuiTextField field, String label) {
        drawString(fontRendererObj, GuiText.tr(label), left, field.yPosition - 13, 0xAAAAAA);
        field.drawTextBox();
    }

    private void focus(GuiTextField next) {
        for (GuiTextField field : fields) field.setFocused(field == next);
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (flow.ready()) {
            for (GuiTextField field : fields) field.mouseClicked(x, y, button);
        }
        super.mouseClicked(x, y, button);
    }

    @Override
    protected void keyTyped(char character, int key) {
        if (key == Keyboard.KEY_ESCAPE) {
            result.accept(null);
        } else if (flow.ready()) {
            if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
                submit();
                return;
            }
            for (int i = 0; i < fields.length; i++) {
                if (!fields[i].isFocused()) continue;
                if (key == Keyboard.KEY_TAB) {
                    focus(fields[Math.floorMod(i + (isShiftKeyDown() ? -1 : 1), fields.length)]);
                } else fields[i].textboxKeyTyped(character, key);
                return;
            }
            if (key == Keyboard.KEY_TAB) focus(username);
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == CANCEL) {
            result.accept(null);
            return;
        }
        if (!flow.ready()) return;
        switch (button.id) {
            case REGISTER -> submit();
            case PASSWORD, CONFIRM -> {
                VanillaSecretField field = button.id == PASSWORD ? password : confirm;
                field.reveal(!field.revealed());
                focus(field);
            }
            case PASTE -> {
                invite.setText(RegistrationFlow.inviteFromClipboard(ClipboardHelper.readFromClipboard(), true));
                focus(invite);
            }
        }
    }

    private void submit() {
        if (!current.getAsBoolean()) {
            flow.close();
            clearSecrets();
            message("wawelauth.gui.register.error.changed", Tone.ERROR);
            return;
        }
        password.reveal(false);
        confirm.reveal(false);
        flow.submit(username.getText(), password.value(), confirm.value(), invite.getText());
    }

    private void clearSecrets() {
        password.clear();
        confirm.clear();
        invite.setText("");
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        flow.close();
        clearSecrets();
    }
}
