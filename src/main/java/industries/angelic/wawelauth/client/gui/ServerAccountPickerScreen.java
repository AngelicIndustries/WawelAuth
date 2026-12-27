package industries.angelic.wawelauth.client.gui;

import java.io.File;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntSupplier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.multiplayer.ServerAddress;
import net.minecraft.client.multiplayer.ServerData;

import org.lwjgl.input.Mouse;

import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.layout.IViewport;
import com.cleanroommc.modularui.api.layout.IViewportStack;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.drawable.ColorType;
import com.cleanroommc.modularui.drawable.Rectangle;
import com.cleanroommc.modularui.drawable.UITexture;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.utils.HoveredWidgetList;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.Dialog;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.layout.Column;
import com.cleanroommc.modularui.widgets.layout.Row;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.angellib.util.GuiText;
import industries.angelic.angellib.util.drop.GuiTransitionScheduler;
import industries.angelic.wawelauth.client.picker.AccountPicker;
import industries.angelic.wawelauth.wawelclient.AccountActionPolicy;
import industries.angelic.wawelauth.wawelclient.IServerDataExt;
import industries.angelic.wawelauth.wawelclient.ProviderRegistry;
import industries.angelic.wawelauth.wawelclient.ServerBindingPersistence;
import industries.angelic.wawelauth.wawelclient.ServerCapabilities;
import industries.angelic.wawelauth.wawelclient.ServerConnectionProxySupport;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxySettings;
import industries.angelic.wawelauth.wawelclient.http.ProviderProxySupport;

@SideOnly(Side.CLIENT)
public class ServerAccountPickerScreen extends ParentAwareModularScreen {

    private static final ColorType MANAGE_PROVIDER_ICON_COLOR_TYPE = new ColorType(
        "wawelauth:server_picker_manage_provider_icon",
        theme -> WawelAuthStyle.TEXT_SECONDARY);
    private static final ColorType MANAGE_PROVIDER_ICON_HOVER_COLOR_TYPE = new ColorType(
        "wawelauth:server_picker_manage_provider_icon_hover",
        theme -> WawelAuthStyle.TEXT_PRIMARY);
    private static final IDrawable MANAGE_PROVIDER_ICON = manageProviderIcon(
        "wawelauth:server_picker_manage_provider_icon",
        MANAGE_PROVIDER_ICON_COLOR_TYPE);
    private static final IDrawable MANAGE_PROVIDER_ICON_HOVER = manageProviderIcon(
        "wawelauth:server_picker_manage_provider_icon_hover",
        MANAGE_PROVIDER_ICON_HOVER_COLOR_TYPE);
    private static final int ACCOUNT_LABEL_MAX_WIDTH_PX = 153;
    private static final int ACCOUNT_ENTRY_HEIGHT = 16;
    private static final float ACCOUNT_FACE_IDLE_ALPHA = 0.6f;
    private static final int ACCOUNT_LIST_TOP_MARGIN = 4;
    private static final int ACCOUNT_LIST_MAX_VISIBLE_ROWS = 8;
    private static final int CONTENT_PADDING = 6;
    private static final int CONTENT_WIDTH_OFFSET = -CONTENT_PADDING * 2;
    private static final int CLOSE_BUTTON_SIZE = 12;
    private static final int CLOSE_ICON_SIZE = 7;
    private static final int TITLE_WIDTH_OFFSET = CONTENT_WIDTH_OFFSET - CLOSE_BUTTON_SIZE - 4;
    private static final IDrawable CLOSE_ICON = closeIcon(() -> WawelAuthStyle.TEXT_BUTTON_IDLE);
    private static final IDrawable CLOSE_ICON_HOVER = closeIcon(() -> WawelAuthStyle.TEXT_PRIMARY);

    private final PickerTarget target;
    private String trustedLocalProviderName;
    private Runnable initialDialog;

    public static void open(ServerData serverData) {
        AccountNavigator.openPicker(serverData);
    }

    public static void open(ServerData serverData, String statusMessage) {
        AccountNavigator.openPicker(serverData, statusMessage);
    }

    public static void openForJoin(GuiScreen parent, ServerData serverData) {
        AccountNavigator.openForJoin(parent, serverData);
    }

    public static void openForNewWorld(String worldName) {
        AccountNavigator.openForWorld(null, worldName);
    }

    public static void openForWorld(String folderName, String worldName) {
        AccountNavigator.openForWorld(folderName, worldName);
    }

    ServerAccountPickerScreen(PickerTarget target, String statusMessage, PickerTarget.Dialog dialog) {
        super("wawelauth");
        this.target = target;
        openParentOnClose(true);
        populate(getMainPanel(), statusMessage, dialog);
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        // A delegated dialog needs an initialized panel and a live screen context.
        if (initialDialog != null && isActive() && target.picker.isOpen()) {
            Runnable open = initialDialog;
            initialDialog = null;
            open.run();
        }
    }

    @Override
    public ModularPanel buildUI(ModularGuiContext context) {
        // Called from super(), before the request is available.
        return ModularPanel.defaultPanel("wawelauth_server_picker", 200, 80);
    }

    @Override
    public boolean onMousePressed(int button) {
        // ModularUI dispatches clicks to the last rendered hover list. A move and press in one tick can otherwise
        // bind (and join with) the previous row. Refresh the picker hit test at the event coordinates.
        if (getPanelManager().getTopMostPanel() == getMainPanel() && Mouse.getEventButton() == button) {
            Minecraft mc = Minecraft.getMinecraft();
            GuiScreen screen = getScreenWrapper().getGuiScreen();
            int x = Mouse.getEventX() * screen.width / mc.displayWidth;
            int y = screen.height - Mouse.getEventY() * screen.height / mc.displayHeight - 1;
            ModularGuiContext context = getContext();
            if (x != context.getAbsMouseX() || y != context.getAbsMouseY()) {
                context.updateState(x, y, context.getPartialTicks());
                onFrameUpdate();
            }
        }
        return super.onMousePressed(button);
    }

    @Override
    public void onClose() {
        target.picker.cancel();
        super.onClose();
    }

    private void populate(ModularPanel panel, String statusMessage, PickerTarget.Dialog dialog) {
        AccountPicker picker = target.picker;
        boolean singleplayerMode = picker.target.isWorld();
        boolean joining = picker.target == AccountPicker.Target.JOIN;
        File worldDirectory = target.worldDirectory;
        ServerData targetServerData = target.server;
        if (targetServerData == null && !singleplayerMode) {
            WawelAuthStyle.dialog(panel);
            Column content = new Column();
            content.widthRel(1.0f)
                .heightRel(1.0f)
                .padding(CONTENT_PADDING)
                .background(IDrawable.EMPTY)
                .disableHoverBackground()
                .child(
                    new TextWidget<>(GuiText.key("wawelauth.gui.common.no_server_selected"))
                        .widthRelOffset(1.0f, TITLE_WIDTH_OFFSET)
                        .height(14)
                        .color(WawelAuthStyle.THEME_LIGHTER));
            panel.child(content)
                .child(closeButton(panel));
            return;
        }

        long selectedAccountId = picker.selectedId;
        boolean showLocalAuthControls = target.showLocalControls();
        boolean showLocalAuthActions = target.showLocalActions;
        int accountRowCount = picker.rows.size() + (singleplayerMode ? 1 : 0);
        int visibleRowCount = Math.max(1, Math.min(accountRowCount, ACCOUNT_LIST_MAX_VISIBLE_ROWS));
        int listHeight = visibleRowCount * ACCOUNT_ENTRY_HEIGHT;

        int baseHeight = 12 + 14 + ACCOUNT_LIST_TOP_MARGIN * 2 + 18; // padding + title + list margins + manage btn
        if (!singleplayerMode || worldDirectory != null) baseHeight += 21; // server proxy or LAN btn
        if (target.canEditServerLogin) baseHeight += 21;
        if (joining) baseHeight += 21; // cancel btn
        if (showLocalAuthControls) baseHeight += 21; // manage local auth btn
        if (showLocalAuthActions) baseHeight += 23; // login/register row
        if (statusMessage != null && !statusMessage.isEmpty()) baseHeight += 14;

        int panelHeight = baseHeight + listHeight;
        net.minecraft.client.gui.ScaledResolution sr = new net.minecraft.client.gui.ScaledResolution(
            Minecraft.getMinecraft(),
            Minecraft.getMinecraft().displayWidth,
            Minecraft.getMinecraft().displayHeight);
        int maxPanelHeight = sr.getScaledHeight() - 10;
        if (panelHeight > maxPanelHeight) {
            visibleRowCount = Math.max(1, (maxPanelHeight - baseHeight) / ACCOUNT_ENTRY_HEIGHT);
            listHeight = visibleRowCount * ACCOUNT_ENTRY_HEIGHT;
            panelHeight = baseHeight + listHeight;
        }

        panel.height(panelHeight);
        WawelAuthStyle.dialog(panel);

        final ServerCapabilities localAuthCapabilitiesRef = target.localAuth;
        final IPanelHandler serverProxyDialogHandler = !singleplayerMode
            ? IPanelHandler.simple(panel, (parent, player) -> buildServerProxyDialog(targetServerData), true)
            : null;

        LoginDialog loginDialog = LoginDialog.attach(panel, account -> {
            if (isActive() && picker.isOpen()
                && account != null
                && account.getProviderName()
                    .equals(trustedLocalProviderName)) {
                select(PickerTarget.row(account, null), true);
            }
        });
        RegisterDialog registerDialog = RegisterDialog.onRegistered(panel, provider -> {
            if (isActive() && picker.isOpen() && provider.equals(trustedLocalProviderName)) {
                loginDialog.openAfterRegister(provider);
            }
        });

        ListWidget<IWidget, ?> accountList = new AccountListWidget();
        WawelAuthStyle.styleList(accountList);
        accountList.widthRelOffset(1.0f, CONTENT_WIDTH_OFFSET)
            .height(listHeight);

        if (singleplayerMode) {
            accountList.child(buildSingleplayerClearEntry(selectedAccountId));
        }
        for (AccountPicker.Row account : picker.rows) {
            accountList.child(buildAccountEntry(account, selectedAccountId));
        }

        accountList.margin(0, ACCOUNT_LIST_TOP_MARGIN);

        ButtonWidget<?> manageLocalAuthBtn = new ButtonWidget<>();
        manageLocalAuthBtn.widthRelOffset(1.0f, CONTENT_WIDTH_OFFSET)
            .height(18)
            .margin(0, 3, 0, 0)
            .onMousePressed(mouseButton -> {
                leave(() -> AccountNavigator.openForLocalAuth(targetServerData));
                return true;
            });
        WawelAuthStyle.textButton(manageLocalAuthBtn, 180, "wawelauth.gui.server_picker.manage_local_auth");
        manageLocalAuthBtn.setEnabled(target.localAvailable);

        ButtonWidget<?> serverProxyBtn = new ButtonWidget<>();
        serverProxyBtn.widthRelOffset(1.0f, CONTENT_WIDTH_OFFSET)
            .height(18)
            .margin(0, 3, 0, 0)
            .onMousePressed(mouseButton -> {
                if (serverProxyDialogHandler != null) {
                    serverProxyDialogHandler.deleteCachedPanel();
                    serverProxyDialogHandler.openPanel();
                }
                return true;
            });
        WawelAuthStyle.textButton(serverProxyBtn, 180, "wawelauth.gui.server_picker.server_proxy");
        serverProxyBtn.setEnabled(!singleplayerMode && serverProxyDialogHandler != null);

        // Whose players may join, decided with the account the world is played with at the time.
        final IPanelHandler lanDialogHandler = worldDirectory != null
            ? IPanelHandler.simple(panel, (parent, player) -> LanProvidersDialog.build(worldDirectory), true)
            : null;
        ButtonWidget<?> lanBtn = new ButtonWidget<>();
        lanBtn.widthRelOffset(1.0f, CONTENT_WIDTH_OFFSET)
            .height(18)
            .margin(0, 3, 0, 0)
            .onMousePressed(mouseButton -> {
                if (lanDialogHandler != null) {
                    lanDialogHandler.deleteCachedPanel();
                    lanDialogHandler.openPanel();
                }
                return true;
            });
        WawelAuthStyle.textButton(lanBtn, 180, "wawelauth.gui.lan_providers.button");

        if (dialog == PickerTarget.Dialog.PROXY && serverProxyDialogHandler != null) {
            initialDialog = serverProxyDialogHandler::openPanel;
        } else if (dialog == PickerTarget.Dialog.LAN && lanDialogHandler != null) {
            initialDialog = lanDialogHandler::openPanel;
        } else if (target.showLocalActions && target.localAvailable
            && (dialog == PickerTarget.Dialog.LOGIN
                || (dialog == PickerTarget.Dialog.REGISTER && target.canRegister))) {
                    initialDialog = () -> openLocalAuthAction(
                        targetServerData,
                        target.localAuth,
                        loginDialog,
                        registerDialog,
                        dialog == PickerTarget.Dialog.REGISTER);
                }

        Column content = new Column();
        content.widthRel(1.0f)
            .heightRel(1.0f)
            .padding(CONTENT_PADDING)
            .background(IDrawable.EMPTY)
            .disableHoverBackground();
        content.child(
            new TextWidget<>(IKey.str(target.title())).widthRelOffset(1.0f, TITLE_WIDTH_OFFSET)
                .height(14)
                .color(WawelAuthStyle.THEME_LIGHTER));
        content.child(accountList);
        if (statusMessage != null && !statusMessage.isEmpty()) {
            content.child(
                new TextWidget<>(IKey.str(statusMessage)).color(WawelAuthStyle.SUCCESS)
                    .widthRelOffset(1.0f, CONTENT_WIDTH_OFFSET)
                    .height(10)
                    .margin(0, 2));
        }
        ButtonWidget<?> manageAccountsBtn = new ButtonWidget<>();
        manageAccountsBtn.widthRelOffset(1.0f, CONTENT_WIDTH_OFFSET)
            .height(18)
            .onMousePressed(mouseButton -> {
                leave(AccountNavigator::openAccounts);
                return true;
            });
        WawelAuthStyle.textButton(manageAccountsBtn, 180, "wawelauth.gui.common.manage_accounts");
        content.child(manageAccountsBtn);
        if (showLocalAuthControls) {
            content.child(manageLocalAuthBtn);
        }
        if (!singleplayerMode) {
            content.child(serverProxyBtn);
            if (target.canEditServerLogin) {
                ButtonWidget<?> reminder = new ButtonWidget<>();
                reminder.widthRelOffset(1.0f, CONTENT_WIDTH_OFFSET)
                    .height(18)
                    .margin(0, 3, 0, 0)
                    .background(WawelAuthStyle.underlined(WawelAuthStyle.BUTTON_IDLE))
                    .hoverBackground(WawelAuthStyle.underlined(WawelAuthStyle.BUTTON_HOVER))
                    .overlay(
                        IKey.dynamic(() -> GuiText.ellipsizeToPixelWidth(GuiText.tr(target.serverLoginLabel()), 180))
                            .color(
                                () -> reminder.isBelowMouse() ? WawelAuthStyle.TEXT_PRIMARY
                                    : WawelAuthStyle.TEXT_BUTTON_IDLE))
                    .addTooltipLine(GuiText.tr("wawelauth.gui.server_login.tooltip"))
                    .onMousePressed(button -> {
                        if (button == 0) target.cycleServerLogin();
                        return true;
                    });
                content.child(reminder);
            }
        }
        if (joining) {
            ButtonWidget<?> cancelBtn = new ButtonWidget<>();
            cancelBtn.widthRelOffset(1.0f, CONTENT_WIDTH_OFFSET)
                .height(18)
                .margin(0, 3, 0, 0)
                .onMousePressed(mouseButton -> {
                    target.picker.cancel();
                    panel.closeIfOpen();
                    return true;
                });
            WawelAuthStyle.textButton(cancelBtn, 180, "gui.cancel");
            content.child(cancelBtn);
        }
        if (worldDirectory != null) {
            content.child(lanBtn);
        }

        if (showLocalAuthActions) {
            ButtonWidget<?> loginLocalBtn = new ButtonWidget<>();
            loginLocalBtn.width(90)
                .height(18);
            WawelAuthStyle.textButton(loginLocalBtn, 82, "wawelauth.gui.common.login");
            loginLocalBtn.setEnabled(target.localAvailable);
            loginLocalBtn.onMousePressed(mouseButton -> {
                openLocalAuthAction(targetServerData, localAuthCapabilitiesRef, loginDialog, registerDialog, false);
                return true;
            });

            ButtonWidget<?> registerLocalBtn = new ButtonWidget<>();
            registerLocalBtn.width(90)
                .height(18);
            WawelAuthStyle.textButton(registerLocalBtn, 82, "wawelauth.gui.common.register");
            registerLocalBtn.setEnabled(target.canRegister);
            registerLocalBtn.onMousePressed(mouseButton -> {
                openLocalAuthAction(targetServerData, localAuthCapabilitiesRef, loginDialog, registerDialog, true);
                return true;
            });

            content.child(new Widget<>().size(1, 3))
                .child(
                    new Row().widthRelOffset(1.0f, CONTENT_WIDTH_OFFSET)
                        .height(20)
                        .child(loginLocalBtn)
                        .child(new Widget<>().size(6, 18))
                        .child(registerLocalBtn));
        }

        panel.child(content)
            .child(closeButton(panel));
    }

    private void select(AccountPicker.Row selected, boolean fromLogin) {
        ModularPanel panel = getMainPanel();
        target.select(
            selected,
            fromLogin,
            panel::closeIfOpen,
            action -> GuiTransitionScheduler.transition(panel, action));
    }

    private void leave(Runnable action) {
        if (!target.picker.isOpen()) return;
        target.picker.cancel();
        GuiTransitionScheduler.transition(getMainPanel(), action);
    }

    private ButtonWidget<?> closeButton(ModularPanel panel) {
        ButtonWidget<?> button = new ButtonWidget<>();
        WawelAuthStyle.iconButton(button);
        button.size(CLOSE_BUTTON_SIZE, CLOSE_BUTTON_SIZE)
            .right(CONTENT_PADDING)
            .top(CONTENT_PADDING)
            .background(IDrawable.EMPTY)
            .hoverBackground(WawelAuthStyle.rect(WawelAuthStyle.BUTTON_HOVER))
            .overlay(CLOSE_ICON)
            .hoverOverlay(CLOSE_ICON_HOVER)
            .addTooltipLine(GuiText.tr("wawelauth.gui.common.close"))
            .onMousePressed(mouseButton -> {
                target.picker.cancel();
                panel.closeIfOpen();
                return true;
            });
        return button;
    }

    private static IDrawable closeIcon(IntSupplier color) {
        return (context, x, y, width, height, widgetTheme) -> {
            int left = x + (width - CLOSE_ICON_SIZE) / 2;
            int top = y + (height - CLOSE_ICON_SIZE) / 2;
            int argb = color.getAsInt();
            for (int i = 0; i < CLOSE_ICON_SIZE; i++) {
                Gui.drawRect(left + i, top + i, left + i + 1, top + i + 1, argb);
                Gui.drawRect(left + CLOSE_ICON_SIZE - 1 - i, top + i, left + CLOSE_ICON_SIZE - i, top + i + 1, argb);
            }
        };
    }

    private void openLocalAuthAction(ServerData targetServerData, ServerCapabilities capabilities,
        LoginDialog loginDialog, RegisterDialog registerDialog, boolean register) {
        if (capabilities == null || !target.picker.isOpen()) {
            return;
        }

        WawelClient client = WawelClient.instance();
        if (client == null) {
            return;
        }

        AccountPicker.Request request = target.picker.beginRequest();
        ClientProvider trustedProvider = client.getLocalAuthProviderResolver()
            .findExisting(capabilities);
        if (trustedProvider == null) {
            CompletableFuture.supplyAsync(
                () -> client.getLocalAuthProviderResolver()
                    .resolveOrCreate(capabilities))
                .whenComplete(
                    (provider, err) -> Minecraft.getMinecraft()
                        .func_152344_a(() -> {
                            if (!target.picker.isCurrent(request) || !isActive()) return;
                            if (err != null || provider == null) {
                                leave(() -> AccountNavigator.openForLocalAuth(targetServerData));
                                return;
                            }
                            openLocalAuthDialog(capabilities, provider, loginDialog, registerDialog, register);
                        }));
            return;
        }

        openLocalAuthDialog(capabilities, trustedProvider, loginDialog, registerDialog, register);
    }

    private void openLocalAuthDialog(ServerCapabilities capabilities, ClientProvider provider, LoginDialog loginDialog,
        RegisterDialog registerDialog, boolean register) {
        trustedLocalProviderName = provider.getName();
        if (register) {
            registerDialog.open(provider.getName(), AccountActionPolicy.forServer(capabilities, provider));
        } else {
            loginDialog.open(provider.getName());
        }
    }

    private Dialog<Boolean> buildServerProxyDialog(ServerData targetServerData) {
        if (targetServerData == null || !(targetServerData instanceof IServerDataExt)) {
            Dialog<Boolean> dialog = new Dialog<>("wawelauth_server_proxy");
            dialog.setCloseOnOutOfBoundsClick(false);
            return ProxySettingsDialog.messageDialog(dialog, "wawelauth.gui.common.no_server_selected");
        }

        IServerDataExt ext = (IServerDataExt) targetServerData;
        ServerAddress serverAddress = ServerAddress.func_78860_a(targetServerData.serverIP);
        final String targetHost = serverAddress != null ? serverAddress.getIP() : targetServerData.serverIP;
        final int targetPort = serverAddress != null ? serverAddress.getPort() : 25565;
        final String serverName = notBlank(targetServerData.serverName) ? targetServerData.serverName
            : GuiText.tr("wawelauth.gui.common.server");
        final String targetLine = targetHost + ":" + targetPort;

        ProxySettingsDialog.Config cfg = new ProxySettingsDialog.Config();
        cfg.name = "wawelauth_server_proxy";
        cfg.height = 236;
        cfg.subjectLines = Arrays.asList(
            GuiText.key("wawelauth.gui.server_picker.proxy_server_line", serverName),
            GuiText.key("wawelauth.gui.server_picker.proxy_target_line", targetLine));
        cfg.initialSettings = ServerConnectionProxySupport.copySettings(ext.getWawelServerProxySettings());
        cfg.secondaryStatusKey = "wawelauth.gui.server_picker.proxy_status_server";
        cfg.secondaryTestingText = GuiText.tr("wawelauth.gui.server_picker.proxy_testing_server");
        cfg.finisher = formSettings -> {
            ProviderProxySettings normalized = ServerConnectionProxySupport.normalizeSettings(formSettings);
            ServerConnectionProxySupport.validateSettings(normalized);
            return normalized;
        };
        cfg.probe = formSettings -> probeServerProxy(targetHost, targetPort, formSettings);
        cfg.saver = formSettings -> {
            ext.setWawelServerProxySettings(formSettings);
            ServerBindingPersistence.persistServerSelection(targetServerData);
        };
        return ProxySettingsDialog.build(cfg);
    }

    private ProxySettingsDialog.ProbeResult probeServerProxy(String targetHost, int targetPort,
        ProviderProxySettings settings) {
        ProviderProxySettings normalized = ServerConnectionProxySupport.normalizeSettings(settings);
        ServerConnectionProxySupport.validateSettings(normalized);

        ProxySettingsDialog.ProbeResult result = new ProxySettingsDialog.ProbeResult();
        try {
            ProviderProxySupport.probeEndpoint(normalized, 10_000);
            result.proxyOutcome = ProviderRegistry.ProbeOutcome.SUCCESS;
            result.proxyText = GuiText.tr("wawelauth.gui.server_picker.proxy_status_ok");
        } catch (Exception e) {
            result.proxyOutcome = ProviderRegistry.ProbeOutcome.ERROR;
            result.proxyText = describeProxyProbeFailure(normalized, e);
            return result;
        }

        try {
            ServerConnectionProxySupport.probeGameServerConnection(targetHost, targetPort, normalized);
            result.secondaryOutcome = ProviderRegistry.ProbeOutcome.SUCCESS;
            result.secondaryText = GuiText
                .tr("wawelauth.gui.server_picker.proxy_server_ok", targetHost + ":" + targetPort);
        } catch (Exception e) {
            result.secondaryOutcome = ProviderRegistry.ProbeOutcome.ERROR;
            result.secondaryText = describeServerProbeFailure(targetHost, targetPort, e);
        }
        return result;
    }

    private static String describeProxyProbeFailure(ProviderProxySettings settings, Throwable error) {
        String target = settings.getHost() + ":" + settings.getPort();
        String detail = firstMeaningfulMessage(error);
        return detail != null ? "Proxy test failed via " + target + ": " + detail : "Proxy test failed via " + target;
    }

    private static String describeServerProbeFailure(String host, int port, Throwable error) {
        String detail = firstMeaningfulMessage(error);
        String target = host + ":" + port;
        return detail != null ? "Game server test failed via proxy to " + target + ": " + detail
            : "Game server test failed via proxy to " + target;
    }

    private static String firstMeaningfulMessage(Throwable error) {
        Throwable current = error;
        while (current != null) {
            String message = current.getMessage();
            if (message != null) {
                String trimmed = message.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("java.lang.RuntimeException:")) {
                    return trimmed;
                }
            }
            current = current.getCause();
        }
        return null;
    }

    private Row buildAccountEntry(AccountPicker.Row account, long selectedAccountId) {
        int statusColor = StatusColors.getColor(account.status);
        String profileName = account.name != null ? account.name : "?";
        String providerName = account.providerLabel;
        boolean isSelected = selectedAccountId == account.id;

        ButtonWidget<?> manageButton = new ButtonWidget<>();
        WawelAuthStyle.iconButton(manageButton);
        manageButton.size(ACCOUNT_ENTRY_HEIGHT, ACCOUNT_ENTRY_HEIGHT)
            .background(WawelAuthStyle.rect(WawelAuthStyle.BUTTON_IDLE))
            .hoverBackground(WawelAuthStyle.rect(WawelAuthStyle.BUTTON_HOVER))
            .overlay(MANAGE_PROVIDER_ICON)
            .hoverOverlay(MANAGE_PROVIDER_ICON_HOVER)
            .addTooltipLine(GuiText.tr("wawelauth.gui.server_picker.manage_account"))
            .onMousePressed(mouseButton -> {
                leave(() -> AccountNavigator.openForProvider(account.provider, account.id));
                return true;
            });

        AccountSelectButton selectButton = new AccountSelectButton(manageButton);
        WawelAuthStyle.rowButton(selectButton, () -> isSelected);
        selectButton.expanded()
            .height(ACCOUNT_ENTRY_HEIGHT);

        Row dot = new Row() {

            @Override
            public boolean canHover() {
                return false;
            }
        };
        dot.size(8, 8)
            .margin(1, 0)
            .mainAxisAlignment(Alignment.MainAxis.CENTER)
            .crossAxisAlignment(Alignment.CrossAxis.CENTER)
            .background(new Rectangle().color(0xFF2A2A2A))
            .child(nonHoverable(6, 6).background(new Rectangle().color(statusColor)));

        String fullLabel = profileName;
        String displayLabel = GuiText.ellipsizeToPixelWidth(fullLabel, ACCOUNT_LABEL_MAX_WIDTH_PX);
        @SuppressWarnings("unchecked")
        TextWidget<?> label = new TextWidget(IKey.str(displayLabel)) {

            @Override
            public boolean canHoverThrough() {
                return true;
            }
        };
        label.expanded()
            .heightRel(1.0f)
            .color(
                () -> isSelected ? WawelAuthStyle.THEME_LIGHTER
                    : selectButton.isRowHovering() ? WawelAuthStyle.THEME_LIGHTER : WawelAuthStyle.TEXT_SECONDARY);
        label.addTooltipLine(GuiText.tr("wawelauth.gui.server_picker.tooltip.account", fullLabel));
        label.addTooltipLine(GuiText.tr("wawelauth.gui.server_picker.tooltip.provider", providerName));

        Row innerRow = new Row() {

            @Override
            public boolean canHover() {
                return false;
            }
        };
        innerRow.widthRel(1.0f)
            .heightRel(1.0f)
            .crossAxisAlignment(Alignment.CrossAxis.CENTER)
            .child(nonHoverable(2, 1));
        if (account.uuid != null) {
            innerRow.child(
                createFaceWidget(profileName, account.uuid, account.provider)
                    .alpha(() -> isSelected || selectButton.isRowHovering() ? 1.0 : ACCOUNT_FACE_IDLE_ALPHA));
            innerRow.child(nonHoverable(2, 1));
        }
        innerRow.child(dot)
            .child(nonHoverable(2, 1))
            .child(label);

        selectButton.child(innerRow);
        selectButton.onMousePressed(mouseButton -> {
            select(account, false);
            return true;
        });

        Row entryRow = new Row();
        entryRow.widthRel(1.0f)
            .height(ACCOUNT_ENTRY_HEIGHT)
            .crossAxisAlignment(Alignment.CrossAxis.CENTER)
            .child(selectButton)
            .child(new Widget<>().size(1, 1))
            .child(manageButton);

        return entryRow;
    }

    private static IDrawable manageProviderIcon(String name, ColorType colorType) {
        UITexture texture = UITexture.builder()
            .location("wawelauth", "unauthed")
            .fullImage()
            .colorType(colorType)
            .nonOpaque()
            .name(name)
            .build();
        return (context, x, y, width, height, widgetTheme) -> texture
            .draw(context, x + 1, y, width, height, widgetTheme);
    }

    private ButtonWidget<?> buildSingleplayerClearEntry(long selectedAccountId) {
        boolean isSelected = selectedAccountId < 0L;

        ButtonWidget<?> entry = new ButtonWidget<>();
        WawelAuthStyle.rowButton(entry, () -> isSelected);
        entry.widthRel(1.0f)
            .height(16);

        TextWidget<?> label = new TextWidget<>(IKey.str(target.automaticLabel()));
        label.widthRel(1.0f)
            .heightRel(1.0f)
            .color(
                () -> isSelected ? WawelAuthStyle.THEME_LIGHTER
                    : entry.isHovering() ? WawelAuthStyle.THEME_LIGHTER : WawelAuthStyle.TEXT_SECONDARY)
            .margin(2, 0, 0, 0);

        Row row = new Row();
        row.widthRel(1.0f)
            .heightRel(1.0f)
            .crossAxisAlignment(Alignment.CrossAxis.CENTER)
            .child(new Widget<>().size(2, 1))
            .child(label);

        entry.child(row);
        entry.onMousePressed(mouseButton -> {
            select(null, false);
            return true;
        });
        return entry;
    }

    private static boolean notBlank(String value) {
        return value != null && !value.trim()
            .isEmpty();
    }

    private static Widget<?> nonHoverable(int width, int height) {
        NonHoverableWidget w = new NonHoverableWidget();
        w.size(width, height);
        return w;
    }

    private static class NonHoverableWidget extends Widget<NonHoverableWidget> {

        @Override
        public boolean canHover() {
            return false;
        }
    }

    private static class AccountSelectButton extends ButtonWidget<AccountSelectButton> {

        private final ButtonWidget<?> manageButton;

        private AccountSelectButton(ButtonWidget<?> manageButton) {
            this.manageButton = manageButton;
        }

        private boolean isRowHovering() {
            return super.isHovering() || manageButton.isHovering();
        }

        @Override
        public IDrawable getCurrentBackground(WidgetThemeEntry<?> widgetTheme) {
            return manageButton.isHovering() ? getHoverBackground() : super.getCurrentBackground(widgetTheme);
        }
    }

    /**
     * ModularUI 2.3.x tests an absolute mouse position against local scrollbar bounds before walking scroll-widget
     * children. That creates a dead vertical strip whose screen position depends on the panel offset. Account rows
     * already reserve the scrollbar width, so walking them whenever the list itself is hit is safe here.
     */
    private static class AccountListWidget extends ListWidget<IWidget, AccountListWidget> {

        @Override
        public void getWidgetsAt(IViewportStack stack, HoveredWidgetList widgets, int mouseX, int mouseY) {
            if (widgets.peek() == this) {
                IViewport.getChildrenAt(this, stack, widgets, mouseX, mouseY);
            }
        }
    }

    private static FaceWidget createFaceWidget(String displayName, java.util.UUID profileUuid, String providerName) {
        return new FaceWidget(displayName, profileUuid, providerName).size(8, 8);
    }

}
