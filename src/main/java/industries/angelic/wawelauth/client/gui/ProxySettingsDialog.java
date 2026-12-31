package industries.angelic.wawelauth.client.gui;

import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import net.minecraft.client.Minecraft;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.Dialog;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.layout.Column;
import com.cleanroommc.modularui.widgets.layout.Row;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.angellib.util.GuiText;
import industries.angelic.angellib.util.StringUtil;
import industries.angelic.wawelauth.wawelclient.ProviderRegistry;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxySettings;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxyType;
import industries.angelic.wawelauth.wawelclient.http.ProviderProxySupport;

/** ModularUI renderer for provider and server proxy settings. */
@SideOnly(Side.CLIENT)
final class ProxySettingsDialog {

    private ProxySettingsDialog() {}

    static Dialog<Boolean> build(ProxyEditorTarget target, Runnable onSaved, Runnable onClose) {
        Dialog<Boolean> dialog = new Dialog<>(target.provider ? "wawelauth_provider_proxy" : "wawelauth_server_proxy");
        dialog.setCloseOnOutOfBoundsClick(false);

        final ProxyEditor[] persistedSettings = { target.initial };
        final boolean[] proxyEnabled = { persistedSettings[0].enabled };
        final ProviderProxyType[] proxyType = { persistedSettings[0].type };
        final String[] proxyStatusText = { ProxyEditorTarget.notTested() };
        final ProviderRegistry.ProbeOutcome[] proxyStatusOutcome = { ProviderRegistry.ProbeOutcome.NEUTRAL };
        final String[] secondaryStatusText = { target.secondaryIdle };
        final ProviderRegistry.ProbeOutcome[] secondaryStatusOutcome = { ProviderRegistry.ProbeOutcome.NEUTRAL };
        final boolean[] busy = { false };

        TextFieldWidget hostField = new TabTextFieldWidget()
            .hintText(GuiText.tr("wawelauth.gui.account_manager.proxy_address"));
        hostField.expanded()
            .height(18)
            .setMaxLength(255);
        WawelAuthStyle.textField(hostField);

        TextFieldWidget portField = new TabTextFieldWidget()
            .hintText(GuiText.tr("wawelauth.gui.account_manager.proxy_port"));
        portField.width(64)
            .height(18)
            .setMaxLength(5);
        WawelAuthStyle.textField(portField);

        TextFieldWidget usernameField = new TabTextFieldWidget()
            .hintText(GuiText.tr("wawelauth.gui.account_manager.proxy_username"));
        usernameField.widthRel(1.0f)
            .height(18)
            .setMaxLength(128);
        WawelAuthStyle.textField(usernameField);

        PasswordInputWidget passwordField = new PasswordInputWidget()
            .hintText(GuiText.tr("wawelauth.gui.account_manager.proxy_password"))
            .applyWawelAuthStyle();
        passwordField.widthRel(1.0f)
            .height(18)
            .setMaxLength(128);

        Runnable restore = () -> {
            ProxyEditor saved = persistedSettings[0];
            proxyEnabled[0] = saved.enabled;
            proxyType[0] = saved.type;
            hostField.setText(saved.host);
            portField.setText(saved.port);
            usernameField.setText(saved.username);
            passwordField.setText(saved.password);
        };
        restore.run();
        Supplier<ProxyEditor> draft = () -> new ProxyEditor(
            proxyEnabled[0],
            proxyType[0],
            hostField.getText(),
            portField.getText(),
            usernameField.getText(),
            passwordField.getText());

        Runnable resetProbeStatus = () -> {
            proxyStatusText[0] = ProxyEditorTarget.notTested();
            proxyStatusOutcome[0] = ProviderRegistry.ProbeOutcome.NEUTRAL;
            secondaryStatusText[0] = target.secondaryIdle;
            secondaryStatusOutcome[0] = ProviderRegistry.ProbeOutcome.NEUTRAL;
        };
        BooleanSupplier dirty = () -> draft.get()
            .differsFrom(persistedSettings[0]);

        ButtonWidget<?> enabledBtn = new ButtonWidget<>();
        enabledBtn.onMousePressed(btn -> {
            proxyEnabled[0] = !proxyEnabled[0];
            resetProbeStatus.run();
            return true;
        });
        WawelAuthStyle.textButton(
            enabledBtn,
            86,
            () -> proxyEnabled[0] ? "wawelauth.gui.account_manager.proxy_enabled"
                : "wawelauth.gui.account_manager.proxy_disabled");

        ButtonWidget<?> typeBtn = new ButtonWidget<>();
        typeBtn.onMousePressed(btn -> {
            proxyType[0] = proxyType[0] == ProviderProxyType.HTTP ? ProviderProxyType.SOCKS : ProviderProxyType.HTTP;
            resetProbeStatus.run();
            return true;
        });
        WawelAuthStyle.textButton(
            typeBtn,
            86,
            () -> proxyType[0] == ProviderProxyType.HTTP ? "wawelauth.gui.account_manager.proxy_type_http"
                : "wawelauth.gui.account_manager.proxy_type_socks");

        ButtonWidget<?> testBtn = new ButtonWidget<>();
        testBtn.setEnabledIf(widget -> !busy[0])
            .onMousePressed(btn -> {
                if (busy[0]) return true;
                try {
                    ProviderProxySettings formSettings = target.settings(draft.get(), true);
                    busy[0] = true;
                    proxyStatusOutcome[0] = ProviderRegistry.ProbeOutcome.NEUTRAL;
                    secondaryStatusOutcome[0] = ProviderRegistry.ProbeOutcome.NEUTRAL;
                    proxyStatusText[0] = GuiText.tr("wawelauth.gui.account_manager.proxy_testing_proxy");
                    secondaryStatusText[0] = target.testing;

                    CompletableFuture.supplyAsync(() -> target.probe(formSettings))
                        .whenComplete(
                            (probeResult, err) -> Minecraft.getMinecraft()
                                .func_152344_a(() -> {
                                    busy[0] = false;
                                    if (err != null) {
                                        proxyStatusOutcome[0] = ProviderRegistry.ProbeOutcome.ERROR;
                                        proxyStatusText[0] = ProxyEditorTarget.message(err);
                                        secondaryStatusOutcome[0] = ProviderRegistry.ProbeOutcome.NEUTRAL;
                                        secondaryStatusText[0] = ProxyEditorTarget.notTested();
                                        return;
                                    }
                                    proxyStatusOutcome[0] = probeResult.proxyOutcome;
                                    proxyStatusText[0] = probeResult.proxyText;
                                    secondaryStatusOutcome[0] = probeResult.secondaryOutcome;
                                    secondaryStatusText[0] = probeResult.secondaryText;
                                }));
                } catch (Exception e) {
                    proxyStatusOutcome[0] = ProviderRegistry.ProbeOutcome.ERROR;
                    proxyStatusText[0] = ProxyEditorTarget.message(e);
                    secondaryStatusOutcome[0] = ProviderRegistry.ProbeOutcome.NEUTRAL;
                    secondaryStatusText[0] = ProxyEditorTarget.notTested();
                }
                return true;
            });
        WawelAuthStyle.textButton(
            testBtn,
            62,
            () -> busy[0] ? "wawelauth.gui.common.working" : "wawelauth.gui.account_manager.proxy_test");

        ButtonWidget<?> applyBtn = new ButtonWidget<>();
        applyBtn.onMousePressed(btn -> {
            if (!dirty.getAsBoolean() || busy[0]) return false;
            try {
                ProviderProxySettings formSettings = target.settings(draft.get(), false);
                target.save(formSettings);
                onSaved.run();
                persistedSettings[0] = ProxyEditor.from(formSettings);
                restore.run();
            } catch (Exception e) {
                proxyStatusOutcome[0] = ProviderRegistry.ProbeOutcome.ERROR;
                proxyStatusText[0] = ProxyEditorTarget.message(e);
            }
            return true;
        });
        WawelAuthStyle
            .primaryButton(applyBtn, 54, "wawelauth.gui.account_manager.apply", () -> dirty.getAsBoolean() && !busy[0]);

        ButtonWidget<?> resetBtn = new ButtonWidget<>();
        resetBtn.onMousePressed(btn -> {
            if (!dirty.getAsBoolean() || busy[0]) return false;
            restore.run();
            resetProbeStatus.run();
            return true;
        });
        WawelAuthStyle.textButton(resetBtn, 54, "wawelauth.gui.common.reset", () -> dirty.getAsBoolean() && !busy[0]);

        ButtonWidget<?> doneBtn = new ButtonWidget<>();
        doneBtn.onMousePressed(btn -> {
            if (dirty.getAsBoolean()) return false;
            onClose.run();
            dialog.closeIfOpen();
            return true;
        });
        WawelAuthStyle.primaryButton(doneBtn, 54, "gui.done", () -> !dirty.getAsBoolean());

        Column content = WawelAuthStyle.form(dialog, 302);
        content.child(
            new TextWidget<>(GuiText.key("wawelauth.gui.account_manager.proxy_settings")).widthRel(1.0f)
                .height(14)
                .color(WawelAuthStyle.THEME_LIGHTER));
        for (String subjectLine : target.subjectLines) {
            content.child(
                new TextWidget<>(IKey.str(subjectLine)).color(WawelAuthStyle.TEXT_SECONDARY)
                    .scale(0.8f)
                    .widthRel(1.0f)
                    .height(10));
        }
        content.child(WawelAuthStyle.formGap())
            .child(WawelAuthStyle.actions(enabledBtn, typeBtn))
            .child(WawelAuthStyle.formGap())
            .child(
                new Row().widthRel(1.0f)
                    .height(18)
                    .child(hostField)
                    .child(new Widget<>().size(6, 18))
                    .child(portField))
            .child(WawelAuthStyle.formGap())
            .child(usernameField)
            .child(WawelAuthStyle.formGap())
            .child(passwordField);
        if (target.provider) {
            content.child(
                new TextWidget<>(
                    IKey.dynamic(() -> unsupportedHttpProxyAuthNote(proxyType[0], usernameField, passwordField)))
                        .color(WawelAuthStyle.DANGER)
                        .widthRel(1.0f)
                        .height(12)
                        .margin(0, 2));
        } else {
            content.child(WawelAuthStyle.formGap());
        }
        content.child(
            new TextWidget<>(
                IKey.dynamic(() -> GuiText.tr("wawelauth.gui.account_manager.proxy_status_proxy", proxyStatusText[0])))
                    .color(() -> probeOutcomeColor(proxyStatusOutcome[0]))
                    .widthRel(1.0f)
                    .height(12))
            .child(new Widget<>().size(1, 3))
            .child(
                new TextWidget<>(IKey.dynamic(() -> GuiText.tr(target.secondaryStatusKey, secondaryStatusText[0])))
                    .color(() -> probeOutcomeColor(secondaryStatusOutcome[0]))
                    .widthRel(1.0f)
                    .height(12))
            .child(WawelAuthStyle.formGap())
            .child(WawelAuthStyle.actions(testBtn, applyBtn, resetBtn, doneBtn));

        return dialog;
    }

    static Dialog<Boolean> messageDialog(Dialog<Boolean> dialog, String messageKey) {
        ButtonWidget<?> closeBtn = new ButtonWidget<>();
        closeBtn.onMousePressed(btn -> {
            dialog.closeIfOpen();
            return true;
        });
        WawelAuthStyle.textButton(closeBtn, 62, "wawelauth.gui.common.close");

        Column root = WawelAuthStyle.form(dialog, 230);
        root.child(
            new TextWidget<>(GuiText.key(messageKey)).widthRel(1.0f)
                .height(14)
                .color(WawelAuthStyle.THEME_LIGHTER))
            .child(WawelAuthStyle.formGap())
            .child(WawelAuthStyle.actions(closeBtn));
        return dialog;
    }

    private static int probeOutcomeColor(ProviderRegistry.ProbeOutcome outcome) {
        if (outcome == ProviderRegistry.ProbeOutcome.SUCCESS) {
            return 0xFF55FF55;
        }
        if (outcome == ProviderRegistry.ProbeOutcome.ERROR) {
            return 0xFFFF5555;
        }
        return PopupFrame.TEXT_SECONDARY;
    }

    private static String unsupportedHttpProxyAuthNote(ProviderProxyType proxyType, TextFieldWidget usernameField,
        PasswordInputWidget passwordField) {
        if (proxyType != ProviderProxyType.HTTP || ProviderProxySupport.isModernHttpProxyAuthAvailable()) {
            return "";
        }
        if (StringUtil.trimToNull(usernameField.getText()) == null
            && StringUtil.trimToNull(passwordField.getText()) == null) {
            return "";
        }
        return GuiText.tr("wawelauth.gui.account_manager.proxy_java8_basic_auth_unsupported");
    }
}
