package industries.angelic.wawelauth.client.gui;

import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;

import org.lwjgl.input.Keyboard;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.angellib.util.GuiText;
import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.auth.LoginFlow;
import industries.angelic.wawelauth.wawelclient.LoginMethod;

/** Vanilla view for the server picker's local sign-in. The caller owns navigation and binding. */
@SideOnly(Side.CLIENT)
final class VanillaLoginScreen extends GuiScreen implements LoginFlow.View {

    private static final int SUBMIT = 0;
    private static final int CANCEL = 1;
    private static final int REVEAL = 2;
    private static final int BROWSER = 3;
    private static final int COPY = 4;

    private final LoginFlow flow;
    private final String provider;
    private final BooleanSupplier current;
    private final Consumer<Long> result;
    private GuiTextField username;
    private VanillaSecretField secret;
    private LoginFlow.Input input;
    private GuiButton submit, reveal, browser, copy;
    private String status = "";
    private String code;
    private Tone tone = Tone.PROGRESS;
    private int left, top, formWidth;

    VanillaLoginScreen(String provider, LoginFlow.Service service, BooleanSupplier current, Consumer<Long> result) {
        this.provider = provider;
        this.current = current;
        this.result = result;
        flow = new LoginFlow(provider, service, task -> mc.func_152344_a(task), this, result);
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        buttonList.clear();
        boolean first = username == null;
        if (first) {
            username = new GuiTextField(fontRendererObj, 0, 0, 0, 20);
            username.setMaxStringLength(64);
            username.setFocused(true);
            secret = new VanillaSecretField(fontRendererObj);
        }
        formWidth = Math.min(244, width - 32);
        left = (width - formWidth) / 2;
        top = (height - (flow.supports(LoginMethod.OAUTH) ? 186 : 162)) / 2;
        position(username, top + 41, formWidth);
        position(secret, top + 84, formWidth - 60);
        reveal = button(REVEAL, left + formWidth - 56, secret.yPosition, 56, "");
        int half = (formWidth - 4) / 2;
        submit = button(SUBMIT, left, top + 142, half, "");
        button(CANCEL, left + formWidth - half, top + 142, half, GuiText.tr("gui.cancel"));
        browser = button(BROWSER, left, top + 166, formWidth, GuiText.tr("wawelauth.gui.common.oauth"));
        copy = button(COPY, left, top + 166, formWidth, GuiText.tr("wawelauth.gui.common.copy"));
        if (first) flow.opened();
        updateButtons();
    }

    private void position(GuiTextField field, int y, int size) {
        field.xPosition = left;
        field.yPosition = y;
        field.width = size;
        field.setSelectionPos(field.getSelectionEnd());
    }

    private GuiButton button(int id, int x, int y, int size, String label) {
        GuiButton button = new GuiButton(id, x, y, size, 20, label);
        buttonList.add(button);
        return button;
    }

    private boolean editing() {
        return input != null || flow.ready();
    }

    private void updateButtons() {
        submit.enabled = editing();
        submit.displayString = GuiText
            .tr(input == null ? "wawelauth.gui.common.login" : "wawelauth.gui.common.continue");
        reveal.enabled = editing();
        reveal.displayString = GuiText.tr(secret.revealed() ? "wawelauth.gui.login.hide" : "wawelauth.gui.login.show");
        browser.visible = flow.supports(LoginMethod.OAUTH) && flow.ready();
        copy.visible = code != null;
    }

    @Override
    public void updateScreen() {
        username.updateCursorCounter();
        secret.updateCursorCounter();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float ticks) {
        drawDefaultBackground();
        String title = GuiText.tr("wawelauth.gui.login.title", ProviderDisplayName.displayName(provider));
        drawCenteredString(fontRendererObj, GuiText.ellipsizeToPixelWidth(title, width - 16), width / 2, top, 0xFFFFFF);
        if (input == null) {
            drawString(fontRendererObj, GuiText.tr("wawelauth.gui.common.username"), left, top + 28, 0xAAAAAA);
            username.drawTextBox();
            drawString(fontRendererObj, GuiText.tr("wawelauth.gui.common.password"), left, top + 71, 0xAAAAAA);
        } else {
            drawCenteredString(
                fontRendererObj,
                GuiText.ellipsizeToPixelWidth(username.getText(), formWidth),
                width / 2,
                top + 18,
                0xAAAAAA);
        }
        secret.drawTextBox();
        List<String> lines = fontRendererObj.listFormattedStringToWidth(status, formWidth);
        int rows = input == null ? 2 : 3;
        int y = top + (input == null ? 112 : 69 - Math.min(rows, lines.size()) * 10);
        int color = tone == Tone.ERROR ? 0xFF7070 : 0xEEEEEE;
        for (int i = 0; i < Math.min(rows, lines.size()); i++) {
            drawCenteredString(fontRendererObj, lines.get(i), width / 2, y + i * 10, color);
        }
        updateButtons();
        super.drawScreen(mouseX, mouseY, ticks);
        if (lines.size() > rows && mouseY >= y && mouseY < y + rows * 10) {
            drawHoveringText(
                fontRendererObj.listFormattedStringToWidth(status, Math.max(72, width / 2 - 24)),
                mouseX,
                mouseY,
                fontRendererObj);
        } else if (code != null && copy.func_146115_a()) {
            drawHoveringText(Collections.singletonList(code), mouseX, mouseY, fontRendererObj);
        }
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (editing()) {
            if (input == null) username.mouseClicked(x, y, button);
            secret.mouseClicked(x, y, button);
        }
        super.mouseClicked(x, y, button);
    }

    private void focusSecret(boolean focus) {
        username.setFocused(!focus);
        secret.setFocused(focus);
    }

    @Override
    protected void keyTyped(char character, int key) {
        if (key == Keyboard.KEY_ESCAPE) {
            result.accept(null);
        } else if (editing()) {
            switch (key) {
                case Keyboard.KEY_RETURN, Keyboard.KEY_NUMPADENTER -> submit();
                case Keyboard.KEY_TAB -> focusSecret(input != null || username.isFocused());
                default -> {
                    if (input == null && username.isFocused()) username.textboxKeyTyped(character, key);
                    else secret.textboxKeyTyped(character, key);
                }
            }
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (!button.enabled || !button.visible) return;
        switch (button.id) {
            case CANCEL -> result.accept(null);
            case SUBMIT -> submit();
            case REVEAL -> {
                secret.reveal(!secret.revealed());
                focusSecret(true);
            }
            case BROWSER -> {
                if (checkProvider()) {
                    secret.clear();
                    flow.browser(username.getText());
                }
            }
            case COPY -> {
                if (code != null) setClipboardString(code);
            }
        }
    }

    private boolean checkProvider() {
        if (current.getAsBoolean()) return true;
        flow.close();
        secret.clear();
        message("wawelauth.gui.login.error.provider_changed", Tone.ERROR);
        return false;
    }

    private void submit() {
        if (!editing() || !checkProvider()) return;
        secret.reveal(false);
        if (input != null) input.submit(secret.value());
        else flow.submit(username.getText(), secret.value());
    }

    @Override
    public void prompt(String message, LoginFlow.Input request) {
        input = request;
        status = message;
        tone = Tone.PROGRESS;
        secret.clear();
        focusSecret(true);
    }

    @Override
    public void message(String key, Tone tone) {
        text(GuiText.tr(key), tone);
    }

    @Override
    public void text(String text, Tone tone) {
        if (input != null) {
            input = null;
            secret.clear();
        }
        status = text == null ? "" : text;
        this.tone = tone;
        if (tone == Tone.ERROR) focusSecret(
            !username.getText()
                .trim()
                .isEmpty());
    }

    @Override
    public void deviceCode(String code) {
        this.code = code;
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        flow.close();
        secret.clear();
    }
}
