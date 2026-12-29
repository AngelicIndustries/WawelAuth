package industries.angelic.wawelauth.client.gui;

import java.util.function.Consumer;

import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.value.StringValue;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.Dialog;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.layout.Column;
import com.cleanroommc.modularui.widgets.layout.Row;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.angellib.util.GuiText;
import industries.angelic.wawelauth.client.ClipboardHelper;
import industries.angelic.wawelauth.client.auth.AccountForm;
import industries.angelic.wawelauth.client.auth.LoginFlow;
import industries.angelic.wawelauth.wawelclient.AccountLogins;
import industries.angelic.wawelauth.wawelclient.LoginMethod;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;

@SideOnly(Side.CLIENT)
public final class LoginDialog {

    private static final int DIALOG_WIDTH = 260;
    private static final int DIRECT_MICROSOFT_DIALOG_HEIGHT = 108;
    private static final int OFFLINE_DIALOG_HEIGHT = 136;
    private static final int PASSWORD_DIALOG_HEIGHT = 150;
    private static final int ROOT_PADDING = 10;
    private static final int FIELD_HEIGHT = 18;
    private static final int BUTTON_HEIGHT = 18;
    private static final int BUTTON_TEXT_MAX_WIDTH = 56;
    private static final int STATUS_MAX_WIDTH_PX = DIALOG_WIDTH - ROOT_PADDING * 2 - 4;

    private static final class LoginStatus extends FormStatus implements LoginFlow.View {

        final PasswordInputWidget password = new PasswordInputWidget().applyWawelAuthStyle();
        final PasswordInputWidget answer = new PasswordInputWidget().applyWawelAuthStyle();
        private final FormStatus detail = new FormStatus();
        private LoginFlow.Input input;

        @Override
        public void prompt(String message, LoginFlow.Input request) {
            String[] lines = message.split("\n", 2);
            super.text(lines[0], AccountForm.Tone.PROGRESS);
            detail.text(lines.length > 1 ? lines[1] : "", AccountForm.Tone.PROGRESS);
            password.setPasswordHidden(true)
                .setText("");
            input = request;
            answer.setPasswordHidden(true)
                .setText("")
                .onEnterPressed(() -> request.submit(answer.getText()));
            GuiFocus.focusAfterOpen(answer.focusTarget());
        }

        @Override
        public void text(String message, AccountForm.Tone tone) {
            if (input != null) {
                input = null;
                detail.text("", AccountForm.Tone.PROGRESS);
                answer.setText("")
                    .onEnterPressed(null);
            }
            super.text(message, tone);
        }
    }

    private final IPanelHandler panelHandler;
    private String providerName;
    private boolean afterRegister;
    private String initialUsername;

    private LoginDialog(ModularPanel parentPanel, Consumer<ClientAccount> onResult) {
        this.panelHandler = IPanelHandler.simple(parentPanel, (parent, player) -> {
            String provider = this.providerName != null ? this.providerName : "";
            String providerLabel = ProviderDisplayName.displayName(provider);
            AccountLogins logins = new AccountLogins(
                WawelClient.instance()
                    .getAccountManager());
            Dialog<Long> dialog = new Dialog<>(
                "wawelauth_login",
                id -> { if (onResult != null) onResult.accept(id == null ? null : logins.resolve(provider, id)); });
            LoginStatus status = new LoginStatus();
            if (afterRegister) status.message("wawelauth.gui.login.status.after_register", AccountForm.Tone.SUCCESS);
            LoginFlow flow = new LoginFlow(provider, logins, FormStatus::dispatch, status, dialog::closeWith);
            dialog.setCloseOnOutOfBoundsClick(false);
            dialog.onCloseAction(flow::close);

            boolean supportsMicrosoftLogin = flow.supports(LoginMethod.MICROSOFT);
            boolean supportsProviderOAuth = flow.supports(LoginMethod.OAUTH);
            boolean supportsPassword = flow.supports(LoginMethod.PASSWORD);
            boolean offlineAccountLogin = flow.supports(LoginMethod.OFFLINE);
            boolean showForm = flow.showForm();
            boolean focusPassword = initialUsername != null && !initialUsername.isEmpty() && supportsPassword;

            TabTextFieldWidget usernameField = new TabTextFieldWidget();
            usernameField.hintText(GuiText.tr("wawelauth.gui.common.username"));
            usernameField.value(new StringValue(this.initialUsername != null ? this.initialUsername : ""));
            usernameField.setFocusOnGuiOpen(showForm && !focusPassword);
            WawelAuthStyle.textField(usernameField);
            PasswordInputWidget passwordField = status.password.hintText(GuiText.tr("wawelauth.gui.common.password"))
                .setFocusOnGuiOpen(showForm && focusPassword);
            if (showForm) {
                GuiFocus.focusAfterOpen(focusPassword ? passwordField.focusTarget() : usernameField);
            }

            ButtonWidget<?> loginBtn = new ButtonWidget<>();
            ButtonWidget<?> cancelBtn = new ButtonWidget<>();
            ButtonWidget<?> oauthBtn = new ButtonWidget<>();
            ButtonWidget<?> copyBtn = new ButtonWidget<>();

            cancelBtn.size(64, BUTTON_HEIGHT)
                .onMousePressed(mouseButton -> {
                    flow.close();
                    dialog.closeWith(null);
                    return true;
                });
            WawelAuthStyle.textButton(cancelBtn, BUTTON_TEXT_MAX_WIDTH, "wawelauth.gui.common.cancel");

            Runnable doLogin = () -> flow.submit(usernameField.getText(), passwordField.getText());
            usernameField.onEnterPressed(doLogin);
            passwordField.onEnterPressed(doLogin);

            loginBtn.size(64, BUTTON_HEIGHT)
                .setEnabledIf(widget -> flow.ready() || status.input != null)
                .onMousePressed(mouseButton -> {
                    if (status.input != null) status.input.submit(status.answer.getText());
                    else doLogin.run();
                    return true;
                });
            String submitKey = offlineAccountLogin ? "wawelauth.gui.common.add" : "wawelauth.gui.common.login";
            WawelAuthStyle.textButton(
                loginBtn,
                BUTTON_TEXT_MAX_WIDTH,
                () -> status.input == null ? submitKey : "wawelauth.gui.common.continue");

            oauthBtn.size(76, BUTTON_HEIGHT)
                .setEnabledIf(widget -> flow.ready())
                .onMousePressed(mouseButton -> {
                    flow.browser(usernameField.getText());
                    return true;
                });
            WawelAuthStyle.textButton(oauthBtn, 68, "wawelauth.gui.common.oauth");

            copyBtn.size(56, BUTTON_HEIGHT)
                .setEnabledIf(widget -> status.deviceCode() != null)
                .onMousePressed(mouseButton -> {
                    if (status.deviceCode() == null) {
                        return true;
                    }
                    ClipboardHelper.copyToClipboard(
                        status.deviceCode(),
                        GuiText.tr("wawelauth.gui.login.status.oauth_code_copied"));
                    return true;
                });
            WawelAuthStyle.textButton(copyBtn, 48, "wawelauth.gui.common.copy");
            copyBtn.tooltipDynamic(tooltip -> {
                if (status.deviceCode() != null) {
                    tooltip.addLine(IKey.str(status.deviceCode()));
                }
            });
            copyBtn.tooltipAutoUpdate(true);

            Row buttonRow = new Row();
            buttonRow.widthRel(1.0f)
                .height(BUTTON_HEIGHT)
                .mainAxisAlignment(Alignment.MainAxis.CENTER)
                .collapseDisabledChild();
            buttonRow.child(cancelBtn);
            if (showForm) {
                buttonRow.child(
                    new Widget<>().size(8, BUTTON_HEIGHT)
                        .setEnabledIf(widget -> flow.ready() || status.input != null))
                    .child(loginBtn);
            }
            if (supportsProviderOAuth) {
                buttonRow.child(
                    new Widget<>().size(8, BUTTON_HEIGHT)
                        .setEnabledIf(widget -> flow.ready()))
                    .child(oauthBtn);
                buttonRow.child(
                    new Widget<>().size(8, BUTTON_HEIGHT)
                        .setEnabledIf(widget -> status.deviceCode() != null))
                    .child(copyBtn);
            }

            Column root = new Column();
            root.widthRel(1.0f)
                .heightRel(1.0f)
                .padding(ROOT_PADDING)
                .background(IDrawable.EMPTY)
                .disableHoverBackground();
            root.child(
                new TextWidget<>(
                    offlineAccountLogin ? GuiText.key("wawelauth.gui.login.offline_title")
                        : GuiText.key("wawelauth.gui.login.title", providerLabel)).widthRel(1.0f)
                            .height(14)
                            .color(WawelAuthStyle.THEME_LIGHTER));

            if (showForm) {
                root.child(new Widget<>().size(1, 8));
                if (offlineAccountLogin) {
                    root.child(
                        new TextWidget<>(GuiText.key("wawelauth.gui.login.offline_notice"))
                            .color(WawelAuthStyle.TEXT_SECONDARY)
                            .scale(0.8f)
                            .widthRel(1.0f)
                            .height(18));
                    root.child(new Widget<>().size(1, 6));
                }
                usernameField.widthRel(1.0f)
                    .height(FIELD_HEIGHT)
                    .setMaxLength(offlineAccountLogin ? 16 : 64);
                if (supportsPassword) {
                    root.child(
                        new ParentWidget<>().widthRel(1.0f)
                            .height(2 * FIELD_HEIGHT + 7)
                            .child(usernameField.setEnabledIf(widget -> status.input == null))
                            .child(
                                passwordField.setMaxLength(128)
                                    .widthRel(1.0f)
                                    .height(FIELD_HEIGHT)
                                    .bottom(0)
                                    .setEnabledIf(widget -> status.input == null))
                            .child(
                                status.widget(STATUS_MAX_WIDTH_PX)
                                    .top(0)
                                    .setEnabledIf(widget -> status.input != null))
                            .child(
                                status.detail.widget(STATUS_MAX_WIDTH_PX)
                                    .top(12)
                                    .setEnabledIf(widget -> status.input != null))
                            .child(
                                status.answer.setMaxLength(128)
                                    .widthRel(1.0f)
                                    .height(FIELD_HEIGHT)
                                    .bottom(0)
                                    .setEnabledIf(widget -> status.input != null)));
                } else {
                    root.child(usernameField);
                }
            } else {
                root.child(new Widget<>().size(1, 10));
                root.child(
                    new TextWidget<>(GuiText.key("wawelauth.gui.login.status.microsoft_starting"))
                        .color(WawelAuthStyle.TEXT_SECONDARY)
                        .widthRel(1.0f)
                        .height(12));
            }

            root.child(new Widget<>().size(1, 8));
            root.child(
                status.widget(STATUS_MAX_WIDTH_PX)
                    .setEnabledIf(widget -> status.input == null))
                .child(new Widget<>().size(1, 10))
                .child(buttonRow);

            WawelAuthStyle.dialog(dialog);
            dialog
                .size(
                    DIALOG_WIDTH,
                    supportsMicrosoftLogin ? DIRECT_MICROSOFT_DIALOG_HEIGHT
                        : (offlineAccountLogin ? OFFLINE_DIALOG_HEIGHT : PASSWORD_DIALOG_HEIGHT))
                .child(root);

            FormStatus.dispatch(flow::opened);
            return dialog;
        }, true);
    }

    public static LoginDialog attach(ModularPanel parentPanel, Consumer<ClientAccount> onResult) {
        return new LoginDialog(parentPanel, onResult);
    }

    public void open(String providerName, String username) {
        this.providerName = providerName;
        this.afterRegister = false;
        this.initialUsername = username != null ? username.trim() : null;
        this.panelHandler.deleteCachedPanel();
        this.panelHandler.openPanel();
    }

    public void open(String providerName) {
        this.open(providerName, null);
    }

    public void openAfterRegister(String providerName) {
        this.providerName = providerName;
        this.afterRegister = true;
        this.initialUsername = null;
        this.panelHandler.deleteCachedPanel();
        this.panelHandler.openPanel();
    }

    public void openMicrosoft(String providerName) {
        open(providerName);
    }
}
