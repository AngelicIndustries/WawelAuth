package industries.angelic.wawelauth.client.gui;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.input.Keyboard;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.client.picker.AccountPicker;
import industries.angelic.wawelauth.compat.ScrollAxis;
import industries.angelic.wawelauth.wawelclient.LegacyWorldAccounts;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;

@SideOnly(Side.CLIENT)
final class VanillaAccountPickerScreen extends LegacyPopupScreen implements PickerPopup.Surface {

    private static final ResourceLocation EDIT_ICON = new ResourceLocation("wawelauth", "textures/unauthed.png");
    private final GuiScreen parent;
    private final PickerTarget target;
    private final PickerPopup popup;
    private final Map<String, ClientProvider> providers = new HashMap<>();
    private final ScrollAxis wheelAxis = new ScrollAxis();

    VanillaAccountPickerScreen(GuiScreen parent, PickerTarget target, String status) {
        super(new StandaloneBackdrop(parent));
        this.parent = parent;
        this.target = target;
        boolean world = target.picker.target.isWorld();
        popup = new PickerPopup(
            target.picker,
            world ? target.worldTitle() : target.server == null ? null : target.server.serverName,
            this::close,
            this::manage,
            row -> target.select(row, false, this::close, this::leave),
            row -> AccountNavigator.openForProvider(row.provider, row.id));
        WawelClient client = WawelClient.instance();
        if (world && client != null) {
            var fallback = LegacyWorldAccounts.fallback(target.worldDirectory, client);
            popup.worldFallback(fallback);
            if (fallback.row.provider != null)
                providers.put(fallback.row.provider, client.resolveProviderByName(fallback.row.provider));
        }
        if (target.worldDirectory != null) popup
            .dialog(LanAccessPopup.KEY + "button", () -> AccountNavigator.openDialog(target, PickerTarget.Dialog.LAN));
        if (target.server != null) popup.dialog(
            "wawelauth.gui.server_picker.server_proxy",
            () -> AccountNavigator.openDialog(target, PickerTarget.Dialog.PROXY));
        if (target.canEditServerLogin) popup.assistance(target::serverLoginKey, target::cycleServerLogin);
        if (target.showLocalControls()) popup.local(
            target.localProvider == null ? null : target.localProvider.getName(),
            target.localAvailable,
            () -> localAction(LocalAuthPopup.Action.REVIEW));
        if (target.showLocalActions) popup.credentials(
            () -> localAction(LocalAuthPopup.Action.LOGIN),
            target.localActions.canRegister() ? () -> localAction(LocalAuthPopup.Action.REGISTER) : null);
        popup.status(status, 0xFF55FF55, null);
        if (client != null) for (AccountPicker.Row row : target.picker.rows) {
            if (!providers.containsKey(row.provider))
                providers.put(row.provider, client.resolveProviderByName(row.provider));
        }
    }

    @Override
    protected PopupView createView() {
        return popup;
    }

    private void localAction(LocalAuthPopup.Action action) {
        if (target.localProvider == null && target.localOffer != null) {
            mc.displayGuiScreen(new LegacyLocalAuthScreen(parent, target, target.localOffer, action));
        } else if (target.matchesLocalProvider(target.localProvider)) {
            if (action == LocalAuthPopup.Action.REVIEW)
                AccountNavigator.openForProvider(target.localProvider.getName(), -1L);
            else AccountNavigator.openVanillaForm(
                parent,
                target.refresh(),
                target.localProvider,
                action == LocalAuthPopup.Action.REGISTER);
        }
    }

    private void manage() {
        if (target.server != null) {
            for (AccountPicker.Row row : target.picker.rows) {
                if (row.id == target.picker.selectedId) {
                    AccountNavigator.openForProvider(row.provider, row.id);
                    return;
                }
            }
        }
        AccountNavigator.openAccounts();
    }

    VanillaAccountPickerScreen refreshed() {
        return new VanillaAccountPickerScreen(parent, target.refresh(), null);
    }

    GuiScreen parentScreen() {
        return parent;
    }

    private void close() {
        mc.displayGuiScreen(parent);
    }

    private void leave(Runnable action) {
        close();
        action.run();
    }

    @Override
    public void onGuiClosed() {
        wheelAxis.stop();
        target.picker.cancel();
    }

    @Override
    protected void keyTyped(char character, int key) {
        PickerPopup.Key input = switch (key) {
            case Keyboard.KEY_TAB -> PickerPopup.Key.TAB;
            case Keyboard.KEY_UP -> PickerPopup.Key.UP;
            case Keyboard.KEY_DOWN -> PickerPopup.Key.DOWN;
            case Keyboard.KEY_PRIOR -> PickerPopup.Key.PAGE_UP;
            case Keyboard.KEY_NEXT -> PickerPopup.Key.PAGE_DOWN;
            case Keyboard.KEY_HOME -> PickerPopup.Key.HOME;
            case Keyboard.KEY_END -> PickerPopup.Key.END;
            case Keyboard.KEY_RETURN, Keyboard.KEY_NUMPADENTER, Keyboard.KEY_SPACE -> PickerPopup.Key.ENTER;
            default -> null;
        };
        if (input == null) {
            if (key == Keyboard.KEY_ESCAPE) close();
            return;
        }
        wheelAxis.stop();
        popup.key(input, isShiftKeyDown());
    }

    @Override
    protected boolean scrollbar(Scrollbar.Event event, int x, int y) {
        if (!super.scrollbar(event, x, y)) return false;
        wheelAxis.stop();
        return true;
    }

    @Override
    protected void wheel(int rows) {
        popup.mouseInput();
        if (!wheelAxis.wheel(popup.offset(), rows * StandalonePickerLayout.ROW, popup.maximum())) popup.scroll(rows);
    }

    @Override
    public void drawScreen(int x, int y, float ticks) {
        popup.position(Math.round(wheelAxis.position(popup.offset(), popup.maximum())));
        super.drawScreen(x, y, ticks);
        PopupView.Control focus = popup.focus();
        if (focus != null) fill(
            focus.x,
            focus.y + focus.height - 1,
            focus.x + focus.width,
            focus.y + focus.height,
            PopupPalette.ACCENT);
    }

    @Override
    public void face(AccountPicker.Row row, int x, int y, boolean active) {
        AccountFace.draw(
            row.name == null ? "?" : row.name,
            row.uuid,
            providers.get(row.provider),
            x,
            y,
            8,
            8,
            active ? 1 : 0.6f);
    }

    @Override
    public void editIcon(int x, int y, int color) {
        PopupFrame.texture(EDIT_ICON, x, y, 16, 16, color);
    }

    @Override
    public void clip(int x, int y, int w, int h) {
        PopupFrame.beginScissor(mc, x, y, w, h);
    }

    @Override
    public void unclip() {
        PopupFrame.endScissor();
    }

    @Override
    public int textWidth(String text) {
        return fontRendererObj.getStringWidth(text);
    }
}
