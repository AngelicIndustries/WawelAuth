package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.PopupPalette.*;

import java.util.function.LongConsumer;

import industries.angelic.wawelauth.wawelclient.AccountLogins;
import industries.angelic.wawelauth.client.gui.ProviderDisplayName;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.Minecraft;
import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.auth.LoginFlow;
import industries.angelic.wawelauth.wawelclient.LoginMethod;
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
    private final String subtitle, prefill;
    private final boolean offline, microsoft;
    private final LoginFlow flow;
    private EditBox username, password;
    private LoginFlow.Input challenge;
    private Button submit;
    private String message = "";
    private int color;

    SignInScreen(Screen parent, String name, String root, String prefill, AccountLogins service, LongConsumer result) {
        super(parent, service.loginMethods(name).contains(LoginMethod.OFFLINE)
            ? I18n.get("wawelauth.gui.login.offline_title") : I18n.get("wawelauth.gui.login.title", ProviderDisplayName.displayName(name)));
        flow = new LoginFlow(name, service, Minecraft.getInstance(), this, result::accept);
        offline = flow.supports(LoginMethod.OFFLINE);
        microsoft = flow.supports(LoginMethod.MICROSOFT);
        subtitle = offline ? I18n.get("wawelauth.gui.login.offline_notice") : microsoft ? I18n.get("wawelauth.gui.common.microsoft") : root;
        this.prefill = prefill;
    }

    @Override
    protected void init() {
        frame(microsoft ? 72 : offline ? 94 : 118);
        String user = username == null ? prefill : username.getValue();
        String secret = password == null ? "" : password.getValue();
        username = new EditBox(font, left + 4, top + 37, inner - 8, 12, Component.translatable("wawelauth.gui.common.username"));
        password = new EditBox(font, left + 4, top + 61, inner - 8, 12, Component.translatable("wawelauth.gui.common.password")) {
            @Override protected MutableComponent createNarrationMessage() { return Component.translatable("wawelauth.gui.common.password"); }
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
        username.visible = challenge == null && !microsoft;
        password.visible = !offline && !microsoft;
        if (!microsoft) setInitialFocus(challenge == null && (offline || user.isEmpty()) ? username : password);
        if (challenge != null) password.setHint(Component.translatable("wawelauth.gui.factor.code"));
        int half = (inner - FORM_GAP) / 2;
        button(left, bottom - CONTROL_HEIGHT, half, I18n.get("wawelauth.gui.common.cancel"), false, this::onClose);
        String action = microsoft ? "Open browser" : I18n.get("wawelauth.gui.common." + (offline ? "add" : "login"));
        submit = button(left + half + FORM_GAP, bottom - CONTROL_HEIGHT, half, action, true, this::submit);
        updateFields();
    }

    private void submit() {
        if (microsoft) { flow.browser(""); return; }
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
        if (!microsoft && flow.ready() && !username.visible) rebuildWidgets();
        username.setEditable(submit.active);
        password.setEditable(submit.active);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if ((username.isFocused() || password.isFocused())
            && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            if (!offline && username.isFocused() && password.getValue().isEmpty()) setFocused(password);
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

    @Override
    protected void content(GuiGraphics g) {
        g.drawString(font, font.plainSubstrByWidth(subtitle, inner), left, top + 16, TEXT_SECONDARY);
        if (username.visible) field(g, username);
        if (password.visible) field(g, password);
        int y = bottom - 39;
        for (var line : font.split(Component.literal(message), inner).stream().limit(2).toList()) {
            g.drawString(font, line, left, y, color);
            y += font.lineHeight;
        }
    }
}
