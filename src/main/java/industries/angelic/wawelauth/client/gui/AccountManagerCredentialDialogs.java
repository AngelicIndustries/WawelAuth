package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;

import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.Dialog;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.layout.Column;
import com.cleanroommc.modularui.widgets.layout.Row;

import industries.angelic.angellib.util.GuiText;
import industries.angelic.wawelauth.wawelclient.ServerBindingPersistence;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;

final class AccountManagerCredentialDialogs {

    private static final int DIALOG_WIDTH = 280;
    private static final int UNAVAILABLE_DIALOG_HEIGHT = 98;
    private static final int CREDENTIAL_DIALOG_HEIGHT = 210;
    private static final int DELETE_DIALOG_HEIGHT = 114;
    private static final int ROOT_PADDING = 10;
    private static final int FIELD_HEIGHT = 18;
    private static final int BUTTON_HEIGHT = 18;
    private static final int BUTTON_TEXT_MAX_WIDTH = 92;
    private static final int STATUS_MAX_WIDTH_PX = DIALOG_WIDTH - ROOT_PADDING * 2 - 4;

    private final AccountManagerScreenState state;
    private final Runnable openCredentialDeleteDialog;
    private final Runnable clearPreview;
    private final Runnable rebuildAccountList;
    private final Runnable requestAccountListRebuild;

    AccountManagerCredentialDialogs(AccountManagerScreenState state, Runnable openCredentialDeleteDialog,
        Runnable clearPreview, Runnable rebuildAccountList, Runnable requestAccountListRebuild) {
        this.state = state;
        this.openCredentialDeleteDialog = openCredentialDeleteDialog;
        this.clearPreview = clearPreview;
        this.rebuildAccountList = rebuildAccountList;
        this.requestAccountListRebuild = requestAccountListRebuild;
    }

    Dialog<Boolean> buildCredentialDialog() {
        Dialog<Boolean> dialog = new Dialog<>("wawelauth_credentials");
        dialog.setCloseOnOutOfBoundsClick(false);
        WawelClient client = WawelClient.instance();
        ClientAccount account = state.selectedAccount;

        String profileName = account != null && account.getProfileName() != null ? account.getProfileName()
            : GuiText.tr("wawelauth.gui.common.account");
        String providerName = account != null ? account.getProviderName() : null;
        AccountActions actions = state.credentialActions();

        if (account == null || client == null || !actions.canManageCredentials()) {
            String reason = account == null ? GuiText.tr("wawelauth.gui.common.no_account_selected")
                : GuiText.tr("wawelauth.gui.account_manager.credentials_unavailable");
            ButtonWidget<?> closeBtn = new ButtonWidget<>();
            closeBtn.size(70, BUTTON_HEIGHT)
                .onMousePressed(btn -> {
                    dialog.closeIfOpen();
                    return true;
                });
            WawelAuthStyle.textButton(closeBtn, 62, "wawelauth.gui.common.close");

            Column root = dialogRoot();
            root.child(
                new TextWidget<>(GuiText.key("wawelauth.gui.account_manager.credentials")).widthRel(1.0f)
                    .height(14)
                    .color(WawelAuthStyle.THEME_LIGHTER))
                .child(new Widget<>().size(1, 8))
                .child(
                    new TextWidget<>(IKey.str(reason)).color(WawelAuthStyle.DANGER)
                        .widthRel(1.0f)
                        .height(12))
                .child(new Widget<>().size(1, 10))
                .child(
                    new Row().widthRel(1.0f)
                        .height(BUTTON_HEIGHT)
                        .mainAxisAlignment(Alignment.MainAxis.CENTER)
                        .child(closeBtn));

            WawelAuthStyle.dialog(dialog);
            dialog.size(DIALOG_WIDTH, UNAVAILABLE_DIALOG_HEIGHT)
                .child(root);
            return dialog;
        }

        PasswordInputWidget code = new PasswordInputWidget().hintText(GuiText.tr("wawelauth.gui.factor.optional"))
            .applyWawelAuthStyle();
        PasswordInputWidget currentPasswordField = new PasswordInputWidget()
            .hintText(GuiText.tr("wawelauth.gui.credentials.current_password"))
            .applyWawelAuthStyle();
        PasswordInputWidget newPasswordField = new PasswordInputWidget()
            .hintText(GuiText.tr("wawelauth.gui.credentials.new_password"))
            .applyWawelAuthStyle();
        PasswordInputWidget confirmPasswordField = new PasswordInputWidget()
            .hintText(GuiText.tr("wawelauth.gui.credentials.confirm_new_password"))
            .applyWawelAuthStyle();
        String[] statusText = { "" };
        boolean[] busy = { false };

        ButtonWidget<?> changePasswordBtn = new ButtonWidget<>();
        changePasswordBtn.size(100, BUTTON_HEIGHT)
            .onMousePressed(btn -> {
                if (busy[0]) return true;

                String currentPassword = currentPasswordField.getText();
                String newPassword = newPasswordField.getText();
                String confirmPassword = confirmPasswordField.getText();

                if (currentPassword == null || currentPassword.isEmpty()) {
                    statusText[0] = GuiText.tr("wawelauth.gui.credentials.error.current_required");
                    return true;
                }
                if (newPassword == null || newPassword.isEmpty()) {
                    statusText[0] = GuiText.tr("wawelauth.gui.credentials.error.new_required");
                    return true;
                }
                if (!newPassword.equals(confirmPassword)) {
                    statusText[0] = GuiText.tr("wawelauth.gui.credentials.error.mismatch");
                    return true;
                }
                if (newPassword.equals(currentPassword)) {
                    statusText[0] = GuiText.tr("wawelauth.gui.credentials.error.same_password");
                    return true;
                }

                busy[0] = true;
                statusText[0] = GuiText.tr("wawelauth.gui.credentials.status.updating");

                client.getAccountManager()
                    .changePassword(account.getId(), currentPassword, newPassword, code.getText())
                    .whenComplete((ignored, err) -> {
                        Minecraft.getMinecraft()
                            .func_152344_a(() -> {
                                busy[0] = false;
                                code.setText("");
                                if (err != null) {
                                    Throwable cause = err.getCause() != null ? err.getCause() : err;
                                    statusText[0] = cause.getMessage();
                                    return;
                                }
                                statusText[0] = GuiText.tr("wawelauth.gui.credentials.status.changed");
                                currentPasswordField.setText("");
                                newPasswordField.setText("");
                                confirmPasswordField.setText("");
                            });
                    });
                return true;
            });
        WawelAuthStyle
            .textButton(changePasswordBtn, BUTTON_TEXT_MAX_WIDTH, "wawelauth.gui.credentials.change_password");

        ButtonWidget<?> deleteServerAccountBtn = new ButtonWidget<>();
        deleteServerAccountBtn.size(106, BUTTON_HEIGHT)
            .onMousePressed(btn -> {
                if (busy[0]) return true;

                String currentPassword = currentPasswordField.getText();
                if (currentPassword == null || currentPassword.isEmpty()) {
                    statusText[0] = GuiText.tr("wawelauth.gui.credentials.error.delete_requires_password");
                    return true;
                }

                state.pendingCredentialDeleteAccountId = account.getId();
                state.pendingCredentialDeleteAccountName = account.getProfileName() != null ? account.getProfileName()
                    : GuiText.tr("wawelauth.gui.common.account");
                state.pendingCredentialDeletePassword = currentPassword;
                state.pendingCredentialDeleteCode = code.getText();
                code.setText("");
                dialog.closeIfOpen();
                openCredentialDeleteDialog.run();
                return true;
            });
        WawelAuthStyle.dangerTextButton(deleteServerAccountBtn, 98, "wawelauth.gui.credentials.delete_account");

        ButtonWidget<?> closeBtn = new ButtonWidget<>();
        closeBtn.size(70, BUTTON_HEIGHT)
            .onMousePressed(btn -> {
                dialog.closeIfOpen();
                return true;
            });
        WawelAuthStyle.textButton(closeBtn, 62, "wawelauth.gui.common.close");

        String selectedText = GuiText
            .tr("wawelauth.gui.credentials.selected", profileName, ProviderDisplayName.displayName(providerName));
        Column root = dialogRoot();
        root.child(
            new TextWidget<>(GuiText.key("wawelauth.gui.account_manager.credentials")).widthRel(1.0f)
                .height(14)
                .color(WawelAuthStyle.THEME_LIGHTER))
            .child(
                new TextWidget<>(IKey.dynamic(() -> GuiText.ellipsizeToPixelWidth(selectedText, STATUS_MAX_WIDTH_PX)))
                    .tooltipDynamic(tooltip -> {
                        if (!GuiText.ellipsizeToPixelWidth(selectedText, STATUS_MAX_WIDTH_PX)
                            .equals(selectedText)) {
                            tooltip.addLine(IKey.str(selectedText));
                        }
                    })
                    .tooltipAutoUpdate(true)
                    .color(WawelAuthStyle.TEXT_SECONDARY)
                    .scale(0.8f)
                    .widthRel(1.0f)
                    .height(10))
            .child(new Widget<>().size(1, 8))
            .child(
                currentPasswordField.widthRel(1.0f)
                    .height(FIELD_HEIGHT)
                    .setMaxLength(128));
        if (actions.canChangePassword()) {
            root.child(new Widget<>().size(1, 7))
                .child(
                    newPasswordField.widthRel(1.0f)
                        .height(FIELD_HEIGHT)
                        .setMaxLength(128))
                .child(new Widget<>().size(1, 7))
                .child(
                    confirmPasswordField.widthRel(1.0f)
                        .height(FIELD_HEIGHT)
                        .setMaxLength(128));
        }
        Row bottom = new Row();
        bottom.widthRel(1.0f)
            .height(BUTTON_HEIGHT)
            .mainAxisAlignment(Alignment.MainAxis.CENTER);
        if (actions.canManageFactors()) {
            root.child(new Widget<>().size(1, 5))
                .child(
                    code.widthRel(1.0f)
                        .height(FIELD_HEIGHT)
                        .setMaxLength(22));
            ButtonWidget<?> security = new ButtonWidget<>();
            security.size(128, BUTTON_HEIGHT)
                .onMousePressed(btn -> {
                    if (!busy[0]) {
                        Runnable back = AccountNavigator.returnToManager(
                            dialog.getContext()
                                .getParentScreen(),
                            providerName,
                            account.getId());
                        dialog.closeIfOpen();
                        Minecraft.getMinecraft()
                            .displayGuiScreen(
                                new FactorScreen(
                                    account,
                                    client.getAccountManager()
                                        .factors(account),
                                    back));
                    }
                    return true;
                });
            WawelAuthStyle.textButton(security, 120, "wawelauth.gui.factor.title");
            bottom.child(security)
                .child(new Widget<>().size(8, BUTTON_HEIGHT));
        }
        bottom.child(closeBtn);
        Row buttons = new Row();
        buttons.widthRel(1.0f)
            .height(BUTTON_HEIGHT)
            .mainAxisAlignment(Alignment.MainAxis.CENTER);
        if (actions.canChangePassword()) buttons.child(changePasswordBtn);
        if (actions.canChangePassword() && actions.canDeleteAccount())
            buttons.child(new Widget<>().size(8, BUTTON_HEIGHT));
        if (actions.canDeleteAccount()) buttons.child(deleteServerAccountBtn);
        root.child(new Widget<>().size(1, 8))
            .child(statusText(statusText))
            .child(new Widget<>().size(1, 10))
            .child(buttons)
            .child(new Widget<>().size(1, 8))
            .child(bottom);

        WawelAuthStyle.dialog(dialog);
        dialog
            .size(
                DIALOG_WIDTH,
                CREDENTIAL_DIALOG_HEIGHT + (actions.canManageFactors() ? 23 : 0)
                    - (actions.canChangePassword() ? 0 : 2 * (FIELD_HEIGHT + 7)))
            .child(root);
        return dialog;
    }

    Dialog<Boolean> buildCredentialDeleteDialog() {
        Dialog<Boolean> dialog = new Dialog<>("wawelauth_confirm_delete_server_account");
        dialog.setCloseOnOutOfBoundsClick(false);

        long accountId = state.pendingCredentialDeleteAccountId;
        String accountName = state.pendingCredentialDeleteAccountName != null ? state.pendingCredentialDeleteAccountName
            : GuiText.tr("wawelauth.gui.common.account");
        String currentPassword = state.pendingCredentialDeletePassword;
        String proof = state.pendingCredentialDeleteCode;
        WawelClient client = WawelClient.instance();

        String[] statusText = { "" };
        boolean[] busy = { false };

        ButtonWidget<?> cancelBtn = new ButtonWidget<>();
        cancelBtn.size(64, BUTTON_HEIGHT)
            .onMousePressed(btn -> {
                if (busy[0]) return true;
                clearPendingDeleteState();
                dialog.closeIfOpen();
                return true;
            });
        WawelAuthStyle.textButton(cancelBtn, 56, "wawelauth.gui.common.cancel");

        ButtonWidget<?> deleteBtn = new ButtonWidget<>();
        deleteBtn.size(64, BUTTON_HEIGHT)
            .onMousePressed(btn -> {
                if (busy[0]) return true;

                if (client == null) {
                    statusText[0] = GuiText.tr("wawelauth.gui.common.client_not_running");
                    return true;
                }
                if (accountId < 0L) {
                    statusText[0] = GuiText.tr("wawelauth.gui.common.no_account_selected");
                    return true;
                }
                if (currentPassword == null || currentPassword.isEmpty()) {
                    statusText[0] = GuiText.tr("wawelauth.gui.credentials.error.current_required");
                    return true;
                }

                busy[0] = true;
                statusText[0] = GuiText.tr("wawelauth.gui.credentials.status.deleting");

                client.getAccountManager()
                    .deleteWawelAuthAccount(accountId, currentPassword, proof)
                    .whenComplete((ignored, err) -> {
                        Minecraft.getMinecraft()
                            .func_152344_a(() -> {
                                busy[0] = false;
                                if (err != null) {
                                    Throwable cause = err.getCause() != null ? err.getCause() : err;
                                    statusText[0] = cause.getMessage();
                                    return;
                                }

                                clearPendingDeleteState();
                                ClientAccount current = state.selectedAccount;
                                if (current != null && current.getId() == accountId) {
                                    state.selectedAccount = null;
                                    clearPreview.run();
                                }
                                ServerBindingPersistence.clearMissingAccountBindings(client.getAccountManager());
                                rebuildAccountList.run();
                                requestAccountListRebuild.run();
                                state.textureUploadStatus = GuiText.tr("wawelauth.gui.credentials.status.deleted");
                                dialog.closeIfOpen();
                            });
                    });
                return true;
            });
        WawelAuthStyle.dangerTextButton(deleteBtn, 56, "wawelauth.gui.common.delete");

        Column root = dialogRoot();
        root.child(
            new TextWidget<>(GuiText.key("wawelauth.gui.credentials.delete_title", accountName)).widthRel(1.0f)
                .height(14)
                .color(WawelAuthStyle.THEME_LIGHTER))
            .child(new Widget<>().size(1, 6))
            .child(
                new TextWidget<>(GuiText.key("wawelauth.gui.credentials.delete_warning"))
                    .color(WawelAuthStyle.TEXT_SECONDARY)
                    .scale(0.8f)
                    .widthRel(1.0f)
                    .height(10))
            .child(new Widget<>().size(1, 8))
            .child(statusText(statusText))
            .child(new Widget<>().size(1, 10))
            .child(
                new Row().widthRel(1.0f)
                    .height(BUTTON_HEIGHT)
                    .mainAxisAlignment(Alignment.MainAxis.CENTER)
                    .child(cancelBtn)
                    .child(new Widget<>().size(8, BUTTON_HEIGHT))
                    .child(deleteBtn));

        WawelAuthStyle.dialog(dialog);
        dialog.size(DIALOG_WIDTH, DELETE_DIALOG_HEIGHT)
            .child(root);
        return dialog;
    }

    private static Column dialogRoot() {
        Column root = new Column();
        root.widthRel(1.0f)
            .heightRel(1.0f)
            .padding(ROOT_PADDING)
            .background(IDrawable.EMPTY)
            .disableHoverBackground();
        return root;
    }

    private static TextWidget<?> statusText(String[] statusText) {
        return new TextWidget<>(
            IKey.dynamic(
                () -> GuiText.ellipsizeToPixelWidth(statusText[0] != null ? statusText[0] : "", STATUS_MAX_WIDTH_PX)))
                    .tooltipDynamic(tooltip -> {
                        String fullText = statusText[0];
                        if (fullText != null && !GuiText.ellipsizeToPixelWidth(fullText, STATUS_MAX_WIDTH_PX)
                            .equals(fullText)) {
                            tooltip.addLine(IKey.str(fullText));
                        }
                    })
                    .tooltipAutoUpdate(true)
                    .color(WawelAuthStyle.DANGER)
                    .widthRel(1.0f)
                    .height(12);
    }

    boolean hasPendingDelete() {
        return state.pendingCredentialDeleteAccountId >= 0L;
    }

    void clearPendingDeleteState() {
        state.pendingCredentialDeleteAccountId = -1L;
        state.pendingCredentialDeleteAccountName = null;
        state.pendingCredentialDeletePassword = null;
        state.pendingCredentialDeleteCode = null;
    }
}
