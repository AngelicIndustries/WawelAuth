package industries.angelic.wawelauth.client.gui;

import java.util.Collections;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.value.StringValue;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.Dialog;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.layout.Column;

import industries.angelic.angellib.util.GuiText;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.client.auth.ProviderEditor;
import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.ProviderForms;
import industries.angelic.wawelauth.wawelclient.ProviderRegistry;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;

final class AccountManagerProviderDialogs {

    private static final int DIALOG_WIDTH = 284;
    private static final int PROVIDER_DELETE_DIALOG_WIDTH = 260;
    private static final int FIELD_HEIGHT = 18;
    private static final int STATUS_MAX_WIDTH_PX = DIALOG_WIDTH - WawelAuthStyle.FORM_PADDING * 2 - 4;

    private final AccountManagerScreenState state;
    private final Runnable clearSelectedAccountAndPreview;
    private final Runnable rebuildProviderList;
    private final Runnable rebuildAccountList;
    private final Consumer<ClientProvider> openProviderProxyDialog;
    private final Runnable openProviderDeleteDialog;
    private final Runnable invalidateProviderSettingsDialog;
    private final Runnable closeProviderSettingsDialog;

    AccountManagerProviderDialogs(AccountManagerScreenState state, Runnable clearSelectedAccountAndPreview,
        Runnable rebuildProviderList, Runnable rebuildAccountList, Consumer<ClientProvider> openProviderProxyDialog,
        Runnable openProviderDeleteDialog, Runnable invalidateProviderSettingsDialog,
        Runnable closeProviderSettingsDialog) {
        this.state = state;
        this.clearSelectedAccountAndPreview = clearSelectedAccountAndPreview;
        this.rebuildProviderList = rebuildProviderList;
        this.rebuildAccountList = rebuildAccountList;
        this.openProviderProxyDialog = openProviderProxyDialog;
        this.openProviderDeleteDialog = openProviderDeleteDialog;
        this.invalidateProviderSettingsDialog = invalidateProviderSettingsDialog;
        this.closeProviderSettingsDialog = closeProviderSettingsDialog;
    }

    Dialog<Boolean> buildProviderSettingsDialog() {
        WawelClient client = WawelClient.instance();
        if (client == null || state.pendingProviderSettingsName == null) {
            return unavailableDialog(
                "wawelauth_provider_settings",
                "wawelauth.gui.account_manager.provider_not_available");
        }

        ClientProvider provider = client.getProviderRegistry()
            .getProvider(state.pendingProviderSettingsName);
        if (provider == null) {
            return unavailableDialog("wawelauth_provider_settings", "wawelauth.gui.account_manager.provider_gone");
        }

        Dialog<Boolean> dialog = new Dialog<>("wawelauth_provider_settings");
        dialog.setCloseOnOutOfBoundsClick(false);

        ProviderEditor editor = new ProviderForms(client.getProviderRegistry()).edit(provider);
        final boolean managedProvider = !editor.editable;
        final String[] statusText = { "" };

        TabTextFieldWidget nameField = new TabTextFieldWidget();
        StringValue nameValue = new StringValue(editor.name());
        nameField.value(nameValue);
        nameField.widthRel(1.0f)
            .height(FIELD_HEIGHT)
            .setMaxLength(32);
        nameField.setEnabled(!managedProvider);
        WawelAuthStyle.textField(nameField);

        BooleanSupplier dirty = () -> editor.dirty(nameField.getText());

        Runnable applyNameChange = () -> {
            try {
                String oldName = editor.name();
                String error = editor.apply(nameField.getText());
                if (error != null) {
                    statusText[0] = GuiText.tr(error);
                    return;
                }
                String newName = editor.name();
                state.pendingProviderSettingsName = newName;
                ClientProvider current = state.selectedProvider;
                if (current != null && oldName.equals(current.getName())) {
                    state.selectedProvider = client.getProviderRegistry()
                        .getProvider(newName);
                }

                rebuildProviderList.run();
                rebuildAccountList.run();
                nameValue.setStringValue(newName);
                nameField.setText(newName);
                statusText[0] = "";
            } catch (Exception e) {
                statusText[0] = e.getMessage();
                WawelAuth.debug("Provider rename failed: " + e.getMessage());
            }
        };

        ButtonWidget<?> applyBtn = new ButtonWidget<>();
        applyBtn.onMousePressed(btn -> {
            if (!dirty.getAsBoolean()) return false;
            applyNameChange.run();
            return true;
        });
        WawelAuthStyle.primaryButton(applyBtn, 56, "wawelauth.gui.account_manager.apply", dirty);

        ButtonWidget<?> resetBtn = new ButtonWidget<>();
        resetBtn.onMousePressed(btn -> {
            if (!dirty.getAsBoolean()) return false;
            nameValue.setStringValue(editor.name());
            nameField.setText(editor.name());
            statusText[0] = managedProvider ? GuiText.tr("wawelauth.gui.account_manager.provider_managed_locked") : "";
            return true;
        });
        WawelAuthStyle.textButton(resetBtn, 56, "wawelauth.gui.common.reset", dirty);

        ButtonWidget<?> deleteProviderBtn = new ButtonWidget<>();
        deleteProviderBtn.onMousePressed(btn -> {
            if (managedProvider) {
                statusText[0] = GuiText.tr("wawelauth.gui.account_manager.provider_managed_remove_forbidden");
                return true;
            }

            state.pendingProviderDelete = editor;
            openProviderDeleteDialog.run();
            return true;
        });
        WawelAuthStyle.dangerTextButton(
            deleteProviderBtn,
            92,
            "wawelauth.gui.account_manager.delete_provider",
            () -> !managedProvider);
        deleteProviderBtn.setEnabled(!managedProvider);

        ButtonWidget<?> proxySettingsBtn = new ButtonWidget<>();
        proxySettingsBtn.onMousePressed(btn -> {
            if (BuiltinProviders.isOfflineProvider(editor.name())) {
                statusText[0] = GuiText.tr("wawelauth.gui.account_manager.proxy_not_supported_offline");
                return true;
            }
            ClientProvider currentProvider = client.getProviderRegistry()
                .getProvider(editor.name());
            if (currentProvider == null) {
                statusText[0] = GuiText.tr("wawelauth.gui.account_manager.provider_gone");
                return true;
            }
            openProviderProxyDialog.accept(currentProvider);
            return true;
        });
        WawelAuthStyle.textButton(proxySettingsBtn, 92, "wawelauth.gui.account_manager.proxy_settings");
        proxySettingsBtn.setEnabledIf(widget -> !BuiltinProviders.isOfflineProvider(editor.name()));

        ButtonWidget<?> doneBtn = new ButtonWidget<>();
        doneBtn.onMousePressed(btn -> {
            if (dirty.getAsBoolean()) return false;
            state.pendingProviderSettingsName = null;
            dialog.closeIfOpen();
            return true;
        });
        WawelAuthStyle.primaryButton(doneBtn, 56, "gui.done", () -> !dirty.getAsBoolean());

        nameField.onEnterPressed(() -> {
            if (dirty.getAsBoolean()) {
                applyNameChange.run();
            }
        });

        Column root = WawelAuthStyle.form(dialog, DIALOG_WIDTH);
        root.child(
            new TextWidget<>(GuiText.key("wawelauth.gui.account_manager.provider_settings")).widthRel(1.0f)
                .height(14)
                .color(WawelAuthStyle.THEME_LIGHTER))
            .child(new Widget<>().size(1, 4))
            .child(
                new TextWidget<>(
                    managedProvider
                        ? GuiText.key(
                            "wawelauth.gui.account_manager.provider_line",
                            ProviderDisplayName.displayName(editor.name()))
                        : GuiText.key("wawelauth.gui.account_manager.provider_name"))
                            .color(WawelAuthStyle.TEXT_SECONDARY)
                            .widthRel(1.0f)
                            .height(10));
        if (managedProvider) {
            root.child(new Widget<>().size(1, 3))
                .child(
                    new TextWidget<>(GuiText.key("wawelauth.gui.account_manager.provider_builtin_config_note"))
                        .color(WawelAuthStyle.TEXT_SECONDARY)
                        .scale(0.8f)
                        .widthRel(1.0f)
                        .height(10))
                .child(WawelAuthStyle.formGap())
                .child(WawelAuthStyle.actions(proxySettingsBtn, doneBtn));
        } else {
            root.child(new Widget<>().size(1, 2))
                .child(nameField)
                .child(statusText(statusText).margin(0, 2))
                .child(WawelAuthStyle.actions(proxySettingsBtn, deleteProviderBtn))
                .child(WawelAuthStyle.formGap())
                .child(WawelAuthStyle.actions(applyBtn, resetBtn, doneBtn));
        }

        return dialog;
    }

    Dialog<Boolean> buildProviderDeleteDialog() {
        WawelClient client = WawelClient.instance();
        if (client == null || state.pendingProviderDelete == null) {
            state.pendingProviderDelete = null;
            return unavailableDialog(
                "wawelauth_confirm_delete_provider",
                "wawelauth.gui.account_manager.provider_not_available");
        }

        ProviderEditor editor = state.pendingProviderDelete;
        final String providerName = editor.name();
        if (!editor.editable) {
            state.pendingProviderDelete = null;
            return unavailableDialog(
                "wawelauth_confirm_delete_provider",
                "wawelauth.gui.account_manager.provider_managed_remove_forbidden");
        }

        Dialog<Boolean> dialog = new Dialog<>("wawelauth_confirm_delete_provider");
        dialog.setCloseOnOutOfBoundsClick(false);
        dialog.onCloseAction(() -> state.pendingProviderDelete = null);

        String[] statusText = { "" };
        int titleMaxWidthPx = PROVIDER_DELETE_DIALOG_WIDTH - WawelAuthStyle.FORM_PADDING * 2 - 4;

        ButtonWidget<?> cancelBtn = new ButtonWidget<>();
        cancelBtn.onMousePressed(btn -> {
            state.pendingProviderDelete = null;
            dialog.closeIfOpen();
            return true;
        });
        WawelAuthStyle.textButton(cancelBtn, 56, "wawelauth.gui.common.cancel");

        ButtonWidget<?> deleteBtn = new ButtonWidget<>();
        deleteBtn.onMousePressed(btn -> {
            try {
                editor.remove();

                ClientProvider current = state.selectedProvider;
                if (current != null && providerName.equals(current.getName())) {
                    state.selectedProvider = null;
                    clearSelectedAccountAndPreview.run();
                }

                state.pendingProviderDelete = null;
                state.pendingProviderSettingsName = null;
                rebuildProviderList.run();
                rebuildAccountList.run();
                dialog.closeIfOpen();
                closeProviderSettingsDialog.run();
            } catch (Exception e) {
                statusText[0] = e.getMessage();
                WawelAuth.debug("Provider deletion failed: " + e.getMessage());
            }
            return true;
        });
        WawelAuthStyle.dangerTextButton(deleteBtn, 56, "wawelauth.gui.common.delete");

        Column root = WawelAuthStyle.form(dialog, PROVIDER_DELETE_DIALOG_WIDTH);
        root.child(
            new TextWidget<>(
                IKey.dynamic(
                    () -> GuiText.ellipsizeToPixelWidth(
                        GuiText.tr(
                            "wawelauth.gui.account_manager.delete_provider_title",
                            ProviderDisplayName.displayName(providerName)),
                        titleMaxWidthPx))).tooltipDynamic(tooltip -> {
                            String title = GuiText.tr(
                                "wawelauth.gui.account_manager.delete_provider_title",
                                ProviderDisplayName.displayName(providerName));
                            if (!GuiText.ellipsizeToPixelWidth(title, titleMaxWidthPx)
                                .equals(title)) {
                                tooltip.addLine(IKey.str(title));
                            }
                        })
                            .tooltipAutoUpdate(true)
                            .widthRel(1.0f)
                            .height(14)
                            .color(WawelAuthStyle.THEME_LIGHTER))
            .child(WawelAuthStyle.formGap())
            .child(
                new TextWidget<>(GuiText.key("wawelauth.gui.account_manager.delete_provider_warning"))
                    .color(WawelAuthStyle.TEXT_SECONDARY)
                    .scale(0.8f)
                    .widthRel(1.0f)
                    .height(10))
            .child(WawelAuthStyle.formGap())
            .child(
                new TextWidget<>(
                    IKey.dynamic(
                        () -> GuiText
                            .ellipsizeToPixelWidth(statusText[0] != null ? statusText[0] : "", titleMaxWidthPx)))
                                .color(WawelAuthStyle.DANGER)
                                .widthRel(1.0f)
                                .height(12))
            .child(WawelAuthStyle.formGap())
            .child(WawelAuthStyle.actions(cancelBtn, deleteBtn));
        return dialog;
    }

    Dialog<Boolean> buildProviderProxyDialog() {
        WawelClient client = WawelClient.instance();
        if (client == null || state.pendingProviderProxyName == null) {
            return unavailableDialog(
                "wawelauth_provider_proxy",
                "wawelauth.gui.account_manager.provider_not_available");
        }

        ClientProvider provider = client.getProviderRegistry()
            .getProvider(state.pendingProviderProxyName);
        if (provider == null) {
            return unavailableDialog("wawelauth_provider_proxy", "wawelauth.gui.account_manager.provider_gone");
        }

        ProxySettingsDialog.Config cfg = new ProxySettingsDialog.Config();
        cfg.name = "wawelauth_provider_proxy";
        cfg.subjectLines = Collections.singletonList(
            GuiText.key(
                "wawelauth.gui.account_manager.provider_line",
                ProviderDisplayName.displayName(provider.getName())));
        cfg.initialSettings = provider.getProxySettings();
        if (BuiltinProviders.isOfflineProvider(provider.getName())) {
            cfg.initialSecondaryText = GuiText.tr("wawelauth.gui.account_manager.proxy_not_supported_offline");
        }
        cfg.secondaryStatusKey = "wawelauth.gui.account_manager.proxy_status_provider_api";
        cfg.secondaryTestingText = GuiText.tr("wawelauth.gui.account_manager.proxy_testing_provider");
        cfg.showHttpAuthNote = true;
        cfg.probe = formSettings -> {
            ProxySettingsDialog.ProbeResult result = new ProxySettingsDialog.ProbeResult();
            try {
                ProviderRegistry.ProviderProbeResult probe = client.getProviderRegistry()
                    .probeProviderConnection(provider.getName(), formSettings);
                result.proxyOutcome = probe.getProxyStatus()
                    .getOutcome();
                result.proxyText = probe.getProxyStatus()
                    .getMessage();
                result.secondaryOutcome = probe.getProviderApiStatus()
                    .getOutcome();
                result.secondaryText = probe.getProviderApiStatus()
                    .getMessage();
            } catch (Exception e) {
                result.secondaryOutcome = ProviderRegistry.ProbeOutcome.ERROR;
                result.secondaryText = ProxySettingsDialog.formatThrowableMessage(e);
            }
            return result;
        };
        cfg.saver = formSettings -> {
            client.getProviderRegistry()
                .updateProxySettings(provider.getName(), formSettings);
            ClientProvider current = state.selectedProvider;
            if (current != null && provider.getName()
                .equals(current.getName())) {
                state.selectedProvider = client.getProviderRegistry()
                    .getProvider(provider.getName());
                state.actions.invalidate();
            }
            invalidateProviderSettingsDialog.run();
        };
        cfg.onClose = () -> state.pendingProviderProxyName = null;
        return ProxySettingsDialog.build(cfg);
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
                    .color(WawelAuthStyle.WARNING)
                    .widthRel(1.0f)
                    .height(12);
    }

    private Dialog<Boolean> unavailableDialog(String dialogName, String messageKey) {
        Dialog<Boolean> dialog = new Dialog<>(dialogName);
        dialog.setCloseOnOutOfBoundsClick(false);
        return ProxySettingsDialog.messageDialog(dialog, messageKey);
    }
}
