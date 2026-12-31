package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.PopupPalette.*;

import java.util.function.LongConsumer;

import industries.angelic.wawelauth.wawelclient.AccountLogins;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.Minecraft;
import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.auth.LoginFlow;
import industries.angelic.wawelauth.wawelclient.DeviceLogin;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

final class BrowserSignInScreen extends AccountPopup implements LoginFlow.View {
    private final DeviceLogin request;
    private final LoginFlow flow;
    private Button copy, submit;
    private boolean started, error;
    private String code;
    private String status = "";

    BrowserSignInScreen(Screen parent, TrustedProvider provider, AccountLogins service, LongConsumer result) {
        super(parent, "Sign in to " + provider.name());
        request = service.device();
        flow = new LoginFlow(provider.name(), service, Minecraft.getInstance(), this, result::accept);
    }

    @Override
    protected void init() {
        frame(108);
        int half = (inner - FORM_GAP) / 2;
        copy = button(left + inner - 74, top + 34, 74, "Copy code", false, () -> {
            if (code != null) {
                minecraft.keyboardHandler.setClipboard(code);
                copy.setMessage(Component.literal("Copied"));
            }
        });
        button(left, bottom - CONTROL_HEIGHT, half, "Cancel", false, this::onClose);
        submit = button(left + half + FORM_GAP, bottom - CONTROL_HEIGHT, half, "Open browser", true, () -> {
            var page = request.page();
            if (flow.ready()) flow.browser("");
            else if (page != null) Util.getPlatform().openUri(page);
        });
        if (!started) {
            started = true;
            flow.browser("");
        }
        updateButtons();
    }

    private void updateButtons() {
        copy.active = code != null;
        submit.active = flow.ready() || code != null;
        submit.setMessage(Component.literal(flow.ready() ? "Try again" : "Open browser"));
    }

    @Override public void removed() {
        request.close();
        flow.close();
    }

    @Override public void message(String key, Tone tone) {
        text("Requesting a sign-in code...", tone);
    }

    @Override public void text(String text, Tone tone) {
        status = text;
        error = tone == Tone.ERROR;
        updateButtons();
    }

    @Override public void deviceCode(String value) {
        code = value;
        copy.setMessage(Component.literal("Copy code"));
        if (code != null) status = "Confirm this code in your browser.";
        updateButtons();
    }

    @Override public void prompt(String message, LoginFlow.Input input) {
        throw new UnsupportedOperationException();
    }

    @Override
    protected void content(GuiGraphics g) {
        var page = request.page();
        if (page != null) g.drawString(font, page.getHost(), left, top + 16, TEXT_SECONDARY);
        int right = copy.getX() - FORM_GAP;
        g.fill(left, top + 34, right, top + 34 + CONTROL_HEIGHT, FIELD);
        g.drawCenteredString(font, code == null ? "..." : font.plainSubstrByWidth(code, right - left - 4),
            (left + right) / 2, top + 39, TEXT_PRIMARY);
        g.drawString(font, font.plainSubstrByWidth(status, inner), left, top + 64, error ? DANGER : TEXT_SECONDARY);
    }
}
