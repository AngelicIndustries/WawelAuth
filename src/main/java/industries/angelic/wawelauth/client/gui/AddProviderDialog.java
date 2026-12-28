package industries.angelic.wawelauth.client.gui;

import java.util.function.Consumer;

import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.Dialog;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.layout.Column;
import com.cleanroommc.modularui.widgets.layout.Row;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.angellib.util.GuiText;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.client.auth.ProviderDiscovery;
import industries.angelic.wawelauth.wawelclient.ProviderForms;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;

@SideOnly(Side.CLIENT)
public final class AddProviderDialog {

    private final Consumer<ClientProvider> onResult;
    private final IPanelHandler discoverHandler;
    private final IPanelHandler confirmHandler;
    private ProviderDiscovery.Review pendingProvider;

    private AddProviderDialog(ModularPanel parentPanel, Consumer<ClientProvider> onResult) {
        this.onResult = onResult;
        this.discoverHandler = IPanelHandler.simple(parentPanel, (parent, player) -> buildDiscoverDialog(), true);
        this.confirmHandler = IPanelHandler.simple(parentPanel, (parent, player) -> buildConfirmDialog(), true);
    }

    public static AddProviderDialog attach(ModularPanel parentPanel, Consumer<ClientProvider> onResult) {
        return new AddProviderDialog(parentPanel, onResult);
    }

    /**
     * Two-phase provider addition:
     * Phase 1: Discover: resolve ALI, fetch metadata + fingerprint (no persist).
     * Phase 2: Confirm: show fingerprint, persist only on explicit "Trust".
     */
    public void open() {
        this.pendingProvider = null;
        this.discoverHandler.deleteCachedPanel();
        this.discoverHandler.openPanel();
    }

    private Dialog<ClientProvider> buildDiscoverDialog() {
        Dialog<ClientProvider> dialog = new Dialog<>("wawelauth_add_provider", this.onResult);
        dialog.setCloseOnOutOfBoundsClick(false);

        TabTextFieldWidget nameField = new TabTextFieldWidget();
        WawelAuthStyle.textField(nameField);
        nameField.hintText(GuiText.tr("wawelauth.gui.add_provider.hint.display_name"));
        TabTextFieldWidget urlField = new TabTextFieldWidget();
        WawelAuthStyle.textField(urlField);
        urlField.hintText(GuiText.tr("wawelauth.gui.add_provider.hint.url"));

        FormStatus status = new FormStatus();
        ProviderDiscovery discovery = new ProviderDiscovery(
            new ProviderForms(
                WawelClient.instance()
                    .getProviderRegistry()),
            FormStatus::dispatch,
            status,
            review -> {
                pendingProvider = review;
                dialog.closeIfOpen();
                confirmHandler.deleteCachedPanel();
                confirmHandler.openPanel();
            });
        dialog.onCloseAction(discovery::close);

        ButtonWidget<?> discoverBtn = new ButtonWidget<>();
        ButtonWidget<?> cancelBtn = new ButtonWidget<>();

        cancelBtn.size(60, 18)
            .onMousePressed(mouseButton -> {
                discovery.close();
                dialog.closeWith(null);
                return true;
            });
        WawelAuthStyle.textButton(cancelBtn, 52, "wawelauth.gui.common.cancel");

        Runnable doDiscover = () -> discovery.submit(nameField.getText(), urlField.getText());
        nameField.onEnterPressed(doDiscover);
        urlField.onEnterPressed(doDiscover);

        discoverBtn.size(70, 18)
            .onMousePressed(mouseButton -> {
                doDiscover.run();
                return true;
            });
        WawelAuthStyle.textButton(discoverBtn, 62, "wawelauth.gui.add_provider.discover");

        WawelAuthStyle.dialog(dialog);
        dialog.size(240, 155)
            .child(
                new Column().widthRel(1.0f)
                    .heightRel(1.0f)
                    .padding(8)
                    .background(IDrawable.EMPTY)
                    .disableHoverBackground()
                    .child(
                        new TextWidget<>(GuiText.key("wawelauth.gui.add_provider.title")).widthRel(1.0f)
                            .height(12)
                            .color(WawelAuthStyle.THEME_LIGHTER))
                    .child(
                        nameField.widthRel(1.0f)
                            .height(18)
                            .setMaxLength(32)
                            .margin(0, 3))
                    .child(
                        urlField.widthRel(1.0f)
                            .height(18)
                            .setMaxLength(256)
                            .margin(0, 3))
                    .child(
                        status.widget(220)
                            .margin(0, 2))
                    .child(
                        new Row().widthRel(1.0f)
                            .height(20)
                            .mainAxisAlignment(Alignment.MainAxis.CENTER)
                            .child(cancelBtn)
                            .child(new Widget<>().size(6, 18))
                            .child(discoverBtn)));

        return dialog;
    }

    private Dialog<ClientProvider> buildConfirmDialog() {
        ProviderDiscovery.Review provider = this.pendingProvider;
        this.pendingProvider = null;
        Dialog<ClientProvider> dialog = new Dialog<>("wawelauth_confirm_provider", this.onResult);
        dialog.setCloseOnOutOfBoundsClick(false);

        if (provider == null) {
            ButtonWidget<?> closeBtn = new ButtonWidget<>();
            closeBtn.size(60, 18)
                .onMousePressed(mouseButton -> {
                    dialog.closeWith(null);
                    return true;
                });
            WawelAuthStyle.textButton(closeBtn, 52, "wawelauth.gui.common.close");
            WawelAuthStyle.dialog(dialog);
            dialog.size(220, 80)
                .child(
                    new Column().widthRel(1.0f)
                        .heightRel(1.0f)
                        .padding(8)
                        .background(IDrawable.EMPTY)
                        .disableHoverBackground()
                        .child(
                            new TextWidget<>(GuiText.key("wawelauth.gui.add_provider.no_pending")).widthRel(1.0f)
                                .height(12)
                                .color(WawelAuthStyle.THEME_LIGHTER))
                        .child(
                            new Row().widthRel(1.0f)
                                .height(20)
                                .margin(0, 4)
                                .mainAxisAlignment(Alignment.MainAxis.CENTER)
                                .child(closeBtn)));
            return dialog;
        }

        dialog.onCloseAction(provider::reject);
        String fingerprint = provider.fingerprint;
        String displayFp = fingerprint != null ? fingerprint : GuiText.tr("wawelauth.gui.add_provider.no_public_key");

        ButtonWidget<?> rejectBtn = new ButtonWidget<>();
        rejectBtn.size(60, 18)
            .onMousePressed(mouseButton -> {
                provider.reject();
                dialog.closeWith(null);
                return true;
            });
        WawelAuthStyle.textButton(rejectBtn, 52, "wawelauth.gui.add_provider.reject");

        ButtonWidget<?> trustBtn = new ButtonWidget<>();
        trustBtn.size(60, 18)
            .onMousePressed(mouseButton -> {
                try {
                    provider.trust();
                    dialog.closeWith(
                        WawelClient.instance()
                            .getProviderRegistry()
                            .getProvider(provider.name));
                } catch (Exception e) {
                    WawelAuth.LOG.warn("Failed to persist provider: {}", e.getMessage());
                    dialog.closeWith(null);
                }
                return true;
            });
        WawelAuthStyle.textButton(trustBtn, 52, "wawelauth.gui.add_provider.trust");

        WawelAuthStyle.dialog(dialog);
        dialog.size(280, 130)
            .child(
                new Column().widthRel(1.0f)
                    .heightRel(1.0f)
                    .padding(8)
                    .background(IDrawable.EMPTY)
                    .disableHoverBackground()
                    .child(
                        new TextWidget<>(GuiText.key("wawelauth.gui.add_provider.confirm_title", provider.name))
                            .widthRel(1.0f)
                            .height(12)
                            .color(WawelAuthStyle.THEME_LIGHTER))
                    .child(
                        new TextWidget<>(GuiText.key("wawelauth.gui.common.api_root", provider.root))
                            .color(WawelAuthStyle.TEXT_SECONDARY)
                            .scale(0.8f)
                            .widthRel(1.0f)
                            .height(10)
                            .margin(0, 2))
                    .child(
                        new TextWidget<>(GuiText.key("wawelauth.gui.common.fingerprint")).widthRel(1.0f)
                            .height(10)
                            .color(WawelAuthStyle.TEXT_SECONDARY)
                            .margin(0, 2))
                    .child(
                        new TextWidget<>(IKey.str(displayFp)).color(WawelAuthStyle.FINGERPRINT)
                            .scale(0.7f)
                            .widthRel(1.0f)
                            .height(10)
                            .margin(0, 2))
                    .child(
                        new Row().widthRel(1.0f)
                            .height(20)
                            .margin(0, 4)
                            .mainAxisAlignment(Alignment.MainAxis.CENTER)
                            .child(rejectBtn)
                            .child(new Widget<>().size(6, 18))
                            .child(trustBtn)));
        return dialog;
    }
}
