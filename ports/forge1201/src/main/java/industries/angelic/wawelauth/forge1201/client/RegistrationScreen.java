package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.ManagerPanel.COMMON;
import static industries.angelic.wawelauth.client.gui.PopupPalette.*;
import static net.minecraft.client.resources.language.I18n.get;

import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

import net.minecraft.client.gui.screens.Screen;
import industries.angelic.wawelauth.client.auth.AccountForm;
import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.auth.RegistrationFlow;
import industries.angelic.wawelauth.client.gui.ManagerPanel;
import industries.angelic.wawelauth.client.gui.ProviderDisplayName;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import org.lwjgl.glfw.GLFW;

final class RegistrationScreen extends AccountPopup implements AccountForm.View {
    private static final String KEY = "wawelauth.gui.register.";
    private final BooleanSupplier current;
    private final RegistrationFlow flow;
    private final String root, inviteHint;
    private EditBox username, password, confirm, invite;
    private Button submit, paste;
    private String message = "";
    private int color;

    RegistrationScreen(ManagerScreen owner, ManagerPanel panel, TrustedProvider target, AccountActions actions) {
        this(owner, target, actions, () -> panel.current(ClientAccounts.store().registry.getProvider(panel.providerName())),
            id -> owner.reopen(target.name(), id));
    }

    RegistrationScreen(Screen owner, TrustedProvider target, AccountActions actions, BooleanSupplier current,
                       LongConsumer result) {
        super(owner, get(KEY + "title", ProviderDisplayName.displayName(target.name())));
        this.current = current;
        root = target.apiRoot();
        inviteHint = KEY + (actions.requiresInvite() ? "hint.invite_required" : "hint.invite_token");
        flow = new RegistrationFlow(target.name(), actions, ClientAccounts.store().manager::register,
            Minecraft.getInstance(), this, name -> {
                if (!current.getAsBoolean()) onClose();
                else ClientAccounts.openLogin(owner, target, username.getValue().trim(), result, true);
            });
    }

    @Override protected void init() {
        frame(166);
        username = inputField(top + 32, COMMON + "username", value(username), 64, false);
        password = passwordField(top + 56, COMMON + "password", value(password));
        confirm = passwordField(top + 80, KEY + "hint.confirm_password", value(confirm));
        invite = inputField(top + 104, inviteHint, value(invite), 128, true, inner - 48);
        paste = button(left + inner - 42, top + 104, 42, get(COMMON + "paste"), false, () -> {
            invite.setValue(RegistrationFlow.inviteFromClipboard(minecraft.keyboardHandler.getClipboard(), true));
            setFocused(invite);
        });
        setInitialFocus(username);
        int half = (inner - FORM_GAP) / 2;
        button(left, bottom - CONTROL_HEIGHT, half, get(COMMON + "cancel"), false, this::onClose);
        submit = button(left + half + FORM_GAP, bottom - CONTROL_HEIGHT, half, get(COMMON + "register"), true, this::submit);
        updateFields();
    }

    private void updateFields() {
        submit.active = paste.active = flow.ready();
        for (var box : new EditBox[]{username, password, confirm, invite}) {
            box.active = flow.ready();
            box.setEditable(box.active);
        }
    }

    private void submit() {
        if (!flow.ready()) return;
        if (!current.getAsBoolean()) {
            flow.close();
            message(KEY + "error.changed", Tone.ERROR);
            return;
        }
        flow.submit(username.getValue(), password.getValue(), confirm.getValue(), invite.getValue());
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (getFocused() instanceof EditBox && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            submit();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override public void removed() {
        flow.close();
        password.setValue("");
        confirm.setValue("");
        invite.setValue("");
    }

    @Override public void deviceCode(String code) {}
    @Override public void message(String key, Tone tone) { text(get(key), tone); }
    @Override public void text(String text, Tone tone) {
        message = text;
        color = tone == Tone.ERROR ? DANGER : TEXT_SECONDARY;
        updateFields();
    }

    @Override protected void content(GuiGraphics g) {
        small(g, root, left, top + 16, inner, TEXT_SECONDARY);
        field(g, username);
        field(g, password, inner);
        field(g, confirm, inner);
        field(g, invite);
        feedback(g, message, bottom - 39, color);
    }
}
