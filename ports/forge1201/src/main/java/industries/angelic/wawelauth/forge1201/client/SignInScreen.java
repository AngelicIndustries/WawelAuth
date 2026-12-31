package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.PopupPalette.*;

import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.auth.LoginFlow;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

final class SignInScreen extends AccountPopup implements LoginFlow.View {
    private final TrustedProvider provider;
    private final LoginFlow flow;
    private EditBox username, password;
    private LoginFlow.Input challenge;
    private Button submit;
    private String message = "";
    private int color;

    SignInScreen(PickerScreen parent, TrustedProvider provider) {
        super(parent, "Sign in to " + provider.name());
        this.provider = provider;
        this.flow = ClientAccounts.login(provider, this, parent, ClientAccounts.logins(provider));
    }

    @Override
    protected void init() {
        frame(118);
        String user = username == null ? "" : username.getValue();
        String secret = password == null ? "" : password.getValue();
        username = new EditBox(font, left + 4, top + 37, inner - 8, 12, Component.literal("Username"));
        password = new EditBox(font, left + 4, top + 61, inner - 8, 12, Component.literal("Password")) {
            @Override protected MutableComponent createNarrationMessage() { return Component.literal("Password"); }
            @Override public boolean keyPressed(int key, int scan, int modifiers) {
                if (isCopy(key) || isCut(key)) return true;
                return super.keyPressed(key, scan, modifiers);
            }
        };
        for (var box : new EditBox[]{username, password}) {
            box.setBordered(false);
            box.setMaxLength(256);
            box.setHint(box.getMessage());
            addRenderableWidget(box);
        }
        password.setFormatter((value, pos) -> FormattedCharSequence.forward("*".repeat(value.length()), Style.EMPTY));
        username.setValue(user);
        password.setValue(secret);
        username.visible = challenge == null;
        setInitialFocus(challenge == null ? username : password);
        if (challenge != null) password.setHint(Component.literal("Verification code"));
        int half = (inner - FORM_GAP) / 2;
        button(left, bottom - CONTROL_HEIGHT, half, "Cancel", false, this::onClose);
        submit = button(left + half + FORM_GAP, bottom - CONTROL_HEIGHT, half, "Login", true, this::submit);
        updateFields();
    }

    private void submit() {
        if (challenge != null) {
            if (password.getValue().isBlank()) return;
            var input = challenge;
            challenge = null;
            input.submit(password.getValue());
        } else flow.submit(username.getValue(), password.getValue());
        if (!flow.ready()) password.setValue("");
    }

    private void updateFields() {
        submit.active = flow.ready() || challenge != null;
        if (flow.ready() && !username.visible) rebuildWidgets();
        username.setEditable(submit.active);
        password.setEditable(submit.active);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if ((username.isFocused() || password.isFocused())
            && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            if (username.isFocused() && password.getValue().isEmpty()) setFocused(password);
            else submit();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public void removed() {
        flow.close();
        password.setValue("");
    }

    @Override public void message(String key, Tone tone) { text(I18n.get(key), tone); }
    @Override public void text(String text, Tone tone) {
        message = text;
        color = tone == Tone.ERROR ? DANGER : TEXT_SECONDARY;
        updateFields();
    }
    @Override public void deviceCode(String code) {}
    @Override public void prompt(String message, LoginFlow.Input input) {
        challenge = input;
        this.message = message.split("\n", 2)[0];
        color = TEXT_PRIMARY;
        password.setValue("");
        rebuildWidgets();
    }

    private void field(GuiGraphics g, EditBox field) {
        int y = field.getY() - 5;
        g.fill(left, y, left + inner, y + CONTROL_HEIGHT, FIELD);
        g.fill(left, y + CONTROL_HEIGHT - 1, left + inner, y + CONTROL_HEIGHT, field.isFocused() ? 0xFF94E4D3 : FIELD_EDGE);
    }

    @Override
    protected void content(GuiGraphics g) {
        g.drawString(font, font.plainSubstrByWidth(provider.apiRoot(), inner), left, top + 16, TEXT_SECONDARY);
        if (username.visible) field(g, username);
        field(g, password);
        g.drawString(font, font.plainSubstrByWidth(message, inner), left, top + 84, color);
    }
}
