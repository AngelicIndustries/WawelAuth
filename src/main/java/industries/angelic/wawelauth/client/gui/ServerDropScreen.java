package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.multiplayer.ServerData;

import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.factory.ClientGUI;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.layout.Column;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.angellib.util.GuiText;
import industries.angelic.angellib.util.drop.GuiTransitionScheduler;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.wawelclient.ServerBindingPersistence;

/**
 * Overlay screens for the server drag-and-drop flow.
 * <p>
 * Phase 1 (hint): Semi-transparent overlay telling the user to drop to add a server.
 * Phase 2 (confirm): Shows server name and address, asks the user to confirm.
 * On confirm, adds the server to the list and opens the multiplayer menu.
 */
@SideOnly(Side.CLIENT)
public final class ServerDropScreen {

    private static final String HINT_PANEL_NAME = "wawelauth_drop_hint";
    private static final String CONFIRM_PANEL_NAME = "wawelauth_drop_confirm";
    private static final long HINT_STALE_AFTER_MS = 8000L;

    private static volatile boolean hintOpen;
    private static volatile long lastDragPulseMs;

    private ServerDropScreen() {}

    // ── Phase 1: Drag hint ──────────────────────────────────────────────

    public static void showHint() {
        if (hintOpen) return;
        hintOpen = true;
        lastDragPulseMs = System.currentTimeMillis();
        ClientGUI.open(new HintScreen());
    }

    public static void pulseDrag() {
        lastDragPulseMs = System.currentTimeMillis();
    }

    public static void dismissHint() {
        dismissHintThenRun(null);
    }

    /**
     * Dismiss the hint overlay and run an action after the screen has fully torn down.
     * Uses {@link GuiTransitionScheduler#nextTick} to defer, since ModularUI
     * needs a tick to clean up before a new screen can open.
     */
    public static void dismissHintThenRun(Runnable afterDismiss) {
        boolean wasOpen = hintOpen;
        hintOpen = false;
        Minecraft mc = Minecraft.getMinecraft();
        if (wasOpen && mc.currentScreen instanceof com.cleanroommc.modularui.api.IMuiScreen muiScreen) {
            ModularPanel mainPanel = muiScreen.getScreen()
                .getMainPanel();
            if (mainPanel != null && HINT_PANEL_NAME.equals(mainPanel.getName())) {
                mainPanel.closeIfOpen();
                if (afterDismiss != null) {
                    GuiTransitionScheduler.nextTick(afterDismiss);
                }
                return;
            }
        }
        // Hint wasn't showing — run immediately
        if (afterDismiss != null) {
            afterDismiss.run();
        }
    }

    private static final class HintScreen extends ParentAwareModularScreen {

        HintScreen() {
            super("wawelauth");
            openParentOnClose(true);
        }

        @Override
        public ModularPanel buildUI(ModularGuiContext context) {
            ModularPanel panel = ModularPanel.defaultPanel(HINT_PANEL_NAME)
                .size(220, 50)
                .align(Alignment.Center);
            WawelAuthStyle.dialog(panel);
            return panel.child(
                new Column().widthRel(1.0f)
                    .heightRel(1.0f)
                    .background(IDrawable.EMPTY)
                    .disableHoverBackground()
                    .crossAxisAlignment(Alignment.CrossAxis.CENTER)
                    .mainAxisAlignment(Alignment.MainAxis.CENTER)
                    .child(
                        new TextWidget<>(GuiText.key("wawelauth.gui.drop.hint_title")).widthRel(1.0f)
                            .height(14)
                            .color(WawelAuthStyle.THEME_LIGHTER)
                            .alignment(Alignment.Center))
                    .child(
                        new TextWidget<>(GuiText.key("wawelauth.gui.drop.hint_subtitle"))
                            .color(WawelAuthStyle.TEXT_SECONDARY)
                            .scale(0.85f)
                            .widthRel(1.0f)
                            .height(12)
                            .alignment(Alignment.Center)));
        }

        @Override
        public void onUpdate() {
            super.onUpdate();
            if (!hintOpen) {
                getMainPanel().closeIfOpen();
                return;
            }
            if (System.currentTimeMillis() - lastDragPulseMs > HINT_STALE_AFTER_MS) {
                dismissHint();
            }
        }
    }

    // ── Phase 2: Confirmation ───────────────────────────────────────────

    public static void showConfirmation(String serverName, String address) {
        ConfirmScreen.pendingName = serverName;
        ConfirmScreen.pendingAddress = address;
        ClientGUI.open(new ConfirmScreen());
    }

    private static final class ConfirmScreen extends ParentAwareModularScreen {

        private static String pendingName;
        private static String pendingAddress;

        ConfirmScreen() {
            super("wawelauth");
            openParentOnClose(true);
        }

        @Override
        public ModularPanel buildUI(ModularGuiContext context) {
            String name = pendingName;
            String address = pendingAddress;

            ModularPanel panel = ModularPanel.defaultPanel(CONFIRM_PANEL_NAME)
                .align(Alignment.Center);
            ButtonWidget<?> cancelBtn = new ButtonWidget<>();
            cancelBtn.onMousePressed(mouseButton -> {
                panel.closeIfOpen();
                return true;
            });
            WawelAuthStyle.textButton(cancelBtn, 52, "wawelauth.gui.common.cancel");

            ButtonWidget<?> addBtn = new ButtonWidget<>();
            addBtn.onMousePressed(mouseButton -> {
                addServerAndOpen(name, address);
                panel.closeIfOpen();
                return true;
            });
            WawelAuthStyle.primaryButton(addBtn, 72, "wawelauth.gui.drop.add_server");

            WawelAuthStyle.form(panel, 260)
                .child(
                    new TextWidget<>(GuiText.key("wawelauth.gui.drop.confirm_title")).widthRel(1.0f)
                        .height(14)
                        .color(WawelAuthStyle.THEME_LIGHTER))
                .child(
                    new TextWidget<>(IKey.str(name)).color(WawelAuthStyle.TEXT_PRIMARY)
                        .widthRel(1.0f)
                        .height(12)
                        .margin(0, 2))
                .child(
                    new TextWidget<>(IKey.str(address)).color(WawelAuthStyle.TEXT_SECONDARY)
                        .scale(0.85f)
                        .widthRel(1.0f)
                        .height(12)
                        .margin(0, 2))
                .child(WawelAuthStyle.formGap())
                .child(WawelAuthStyle.actions(cancelBtn, addBtn));

            return panel;
        }
    }

    // ── Server list manipulation ────────────────────────────────────────

    private static void addServerAndOpen(String name, String address) {
        Minecraft mc = Minecraft.getMinecraft();

        if (!ServerBindingPersistence.addServer(new ServerData(name, address))) {
            return;
        }

        WawelAuth.LOG.info("[ServerDropScreen] Added server '{}' ({})", name, address);

        // Navigate to the multiplayer menu so the user sees the new entry.
        GuiScreen parent = null;
        if (mc.currentScreen instanceof com.cleanroommc.modularui.api.IMuiScreen muiScreen) {
            parent = muiScreen.getScreen()
                .getContext()
                .getParentScreen();
        }

        // Use the parent screen (main menu or multiplayer) as the back button target.
        GuiScreen backScreen = parent instanceof GuiMainMenu ? parent : new GuiMainMenu();
        GuiTransitionScheduler.nextTick(() -> mc.displayGuiScreen(new GuiMultiplayer(backScreen)));
    }
}
