package industries.angelic.wawelauth.client.gui;

import java.util.Collections;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.input.Keyboard;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.client.ClipboardHelper;
import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.auth.RegistrationFlow;
import industries.angelic.wawelauth.client.gui.PopupFrame.ButtonStyle;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;

@SideOnly(Side.CLIENT)
final class VanillaRegistrationScreen extends VanillaFormScreen {

    private static final int REGISTER = 0;
    private static final int CANCEL = 1;
    private static final int PASTE = 4;
    private static final ResourceLocation CLIPBOARD = new ResourceLocation(
        "wawelauth",
        "textures/gui/clipboard-note.png");

    private final RegistrationFlow flow;
    private final BooleanSupplier current;
    private final Consumer<String> result;
    private final String inviteLabel;
    private StandaloneField username, invite;
    private VanillaSecretField password, confirm;
    private StandaloneField[] fields;
    private GuiButton submit, paste;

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
            username = new StandaloneField(fontRendererObj, GuiText.tr("wawelauth.gui.common.username"));
            username.setMaxStringLength(64);
            username.setFocused(true);
            password = new VanillaSecretField(fontRendererObj, GuiText.tr("wawelauth.gui.common.password"));
            confirm = new VanillaSecretField(
                fontRendererObj,
                GuiText.tr("wawelauth.gui.register.hint.confirm_password"));
            invite = new StandaloneField(fontRendererObj, GuiText.tr(inviteLabel));
            invite.setMaxStringLength(128);
            fields = new StandaloneField[] { username, password, confirm, invite };
        }
        arrange();
    }

    @Override
    void arrange() {
        form(title("wawelauth.gui.register.title"), 240, 3 * STEP + ROW, 1, true);
        username.place(left, bodyY, formWidth);
        password.place(left, bodyY + STEP, formWidth);
        confirm.place(left, bodyY + STEP * 2, formWidth);
        invite.place(left, bodyY + STEP * 3, formWidth - GAP - ROW);
        paste = button(PASTE, left + formWidth - ROW, bodyY + STEP * 3, ROW, "");
        action(CANCEL, 0, 2, 0, "gui.cancel", ButtonStyle.NORMAL);
        submit = action(REGISTER, 1, 2, 0, "wawelauth.gui.common.register", ButtonStyle.PRIMARY);
        submit.enabled = paste.enabled = flow.ready();
    }

    @Override
    public void updateScreen() {
        for (StandaloneField field : fields) field.updateCursorCounter();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float ticks) {
        background();
        for (StandaloneField field : fields) field.draw(mouseX, mouseY);
        submit.enabled = paste.enabled = flow.ready();
        super.drawScreen(mouseX, mouseY, ticks);
        boolean hover = paste.func_146115_a();
        PopupFrame.texture(
            CLIPBOARD,
            paste.xPosition + 3,
            paste.yPosition + 3,
            12,
            12,
            hover ? PopupFrame.TEXT_PRIMARY : PopupFrame.TEXT_BUTTON_IDLE);
        if (hover) drawHoveringText(
            Collections.singletonList(GuiText.tr("wawelauth.gui.common.paste_clipboard")),
            mouseX,
            mouseY,
            fontRendererObj);
    }

    private void focus(StandaloneField next) {
        for (StandaloneField field : fields) field.setFocused(field == next);
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (flow.ready()) {
            for (StandaloneField field : fields) field.mouseClicked(x, y, button);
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
