package industries.angelic.wawelauth.mc1201.client;

import static industries.angelic.wawelauth.client.gui.ManagerPanel.*;
import static industries.angelic.wawelauth.client.gui.PopupPalette.*;
import static net.minecraft.client.resources.language.I18n.get;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

import industries.angelic.wawelauth.client.gui.AccountActionIcon;
import industries.angelic.wawelauth.client.gui.ManagerMenu;
import industries.angelic.wawelauth.client.gui.ManagerPanel;
import industries.angelic.wawelauth.client.gui.ManagerView;
import industries.angelic.wawelauth.client.gui.RemoveAccountPopup;
import industries.angelic.wawelauth.client.gui.Scrollbar;
import industries.angelic.wawelauth.client.gui.TextureEditor;
import industries.angelic.wawelauth.client.gui.TextureFileDialogs;
import industries.angelic.wawelauth.client.gui.TextureSave;
import industries.angelic.wawelauth.wawelclient.AccountActionQuery;
import industries.angelic.wawelauth.wawelclient.AccountLogins;
import industries.angelic.wawelauth.wawelclient.AccountSelection;
import industries.angelic.wawelauth.wawelclient.AccountStore;
import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.LocalProviderReferences;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.oauth.ProviderOAuthClients;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;
import industries.angelic.wawelauth.wawelcore.data.TextureType;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;

/** Minecraft widgets and rendering for the shared WA panel. Browsing never binds an account. */
public final class ManagerScreen extends Screen {
    private static final ResourceLocation DRAGON = icon("logo_dragon_outline.png");
    private static final String LOGO_HINT = "Wawel Auth v" + ClientLoader.version();
    static final ResourceLocation ACTIONS = icon("textures/" + AccountActionIcon.PATH + ".png");

    private final Screen parent;
    private final AccountStore store = ClientAccounts.store();
    private final ManagerPreview preview = new ManagerPreview();
    private ManagerPanel panel;
    private TrustedProvider destination;
    private final AccountActionQuery actions = new AccountActionQuery();
    private AccountActions visibleActions;
    private boolean loginAvailable;
    private final Drawing drawing = new Drawing();
    private final TextureSave export = new TextureSave();
    private ManagerMenu menu;
    private File directory;
    private int textureActions;
    private ClientAccount lastQuery;

    static ResourceLocation icon(String path) {
        return new ResourceLocation("wawelauth", path);
    }

    public static void addManagerButton(Screen parentScreen, Consumer<Button> add) {
        if (parentScreen instanceof SelectWorldScreen || parentScreen instanceof JoinMultiplayerScreen)
            add.accept(logo(parentScreen));
    }

    private static Button logo(Screen parent) {
        var title = Component.translatable(COMMON + "manage_accounts");
        var logo = new Button(parent.width - 25, 5, 20, 20, title,
            b -> Minecraft.getInstance().setScreen(new ManagerScreen(parent, null)), text -> text.get()) {
            @Override public void renderWidget(GuiGraphics g, int x, int y, float tick) {
                g.blit(DRAGON, getX(), getY(), 0, 0, 20, 20, 20, 20);
                if (isHoveredOrFocused()) g.renderOutline(getX() - 1, getY() - 1, 22, 22, TEXT_PRIMARY);
            }
        };
        logo.active = !ClientAccounts.unavailable();
        logo.setTooltip(Tooltip.create(logo.active ? title : Component.literal("Cannot open WA account store.")));
        return logo;
    }

    ManagerScreen(Screen parent, AccountSelection selected) {
        this(parent, selected == null ? null : selected.providerName(), selected == null ? -1 : selected.id);
    }

    ManagerScreen(Screen parent, String provider, long id) {
        super(Component.translatable(COMMON + "manage_accounts"));
        this.parent = parent;
        refresh(provider, id);
    }

    private void refresh(String provider, long id) {
        actions.invalidate();
        preview.close();
        var providers = store.registry.listProviders();
        var server = Minecraft.getInstance().getCurrentServer();
        String connected = null;
        if (server != null) {
            var local = ((ServerBinding.Entry) server).wawelauth$localProvider();
            if (local != null && server.ip.equals(local.address()))
                connected = LocalProviderReferences.connectedProvider(providers, local.fingerprint());
        }
        panel = new ManagerPanel(providers, store.manager.listAccounts(), connected, provider, id);
    }

    void providerClosed(String original, String name, Screen next) {
        boolean selected = original.equals(panel.providerName());
        refresh(selected ? name : panel.providerName(), selected && name == null ? -1 : panel.accountId());
        rebuildWidgets();
        if (next == this) PopupScreen.returnTo(this);
        else PopupScreen.showOver(this, next);
    }

    void reopen(String provider, long id) {
        refresh(provider, id);
        rebuildWidgets();
        if (minecraft.screen != this) PopupScreen.returnTo(this);
    }

    @Override protected void init() {
        panel.resize(width, height);
        rebuild();
    }

    @Override public void removed() {
        actions.invalidate();
        preview.close();
    }

    @Override public void onClose() {
        PopupScreen.returnTo(parent);
    }

    private void rebuild() {
        clearWidgets();
        menu = null;
        if (lastQuery != panel.account()) {
            lastQuery = panel.account();
            drawing.message(null);
            if (lastQuery != null && lastQuery.getProfileUuid() != null && !panel.offline()
                && !BuiltinProviders.isMojangProvider(panel.providerName()))
                store.manager.refreshUploadSupport(panel.accountId());
        }
        textureActions = rights();
        drawing.clearCopyHint();
        destination = ClientAccounts.providers().stream().filter(p -> p.name().equals(panel.providerName()))
            .findFirst().orElse(null);
        var oauth = ProviderOAuthClients.resolve(panel.providerName());
        loginAvailable = panel.offline() || destination != null && (oauth == null || oauth.matchesRoot(destination.apiRoot()));
        visibleActions = accountActions();
        for (var control : panel.controls(visibleActions, loginAvailable, preview.mode, textureActions))
            addRenderableWidget(new Entry(control));
    }

    private int rights() {
        return TextureEditor.allowedActions(store.manager, panel.provider(), panel.account());
    }

    private AccountActions accountActions() {
        return destination == null ? AccountActions.UNSUPPORTED : actions.current(panel.provider());
    }

    @Override public void tick() {
        actions.update(destination == null ? null : panel.provider(), store.manager::probeAccountActions);
        if (menu == null && (rights() != textureActions || accountActions() != visibleActions)) rebuild();
    }

    boolean current(ManagerPanel subject) {
        return subject == panel && store == ClientAccounts.store()
            && subject.current(store.registry.getProvider(subject.providerName()))
            && subject.currentAccount(store.manager.getAccount(subject.accountId()));
    }

    private void texture(int id) {
        ManagerPanel subject = panel;
        ClientAccount row = panel.account();
        if (row == null || !current(subject)) {
            reopen(panel.providerName(), -1);
            return;
        }
        var type = id == SET_SKIN || id == RESET_SKIN ? TextureType.SKIN : TextureType.CAPE;
        var editor = new TextureScreen(this, subject);
        if (id >= RESET_SKIN) {
            editor.reset(type);
            return;
        }
        boolean skin = type == TextureType.SKIN;
        String title = get(MANAGER + "select_texture_image", get(MANAGER + (skin ? "skin" : "cape")));
        File start = directory;
        TextureFileDialogs.show(minecraft, () -> minecraft.screen == this && panel == subject && panel.account() == row,
            () -> TextureFileDialogs.pickTexture(title, start, skin), file -> {
                directory = file.getParentFile();
                if (current(subject)) editor.select(type, file);
            }, drawing::message);
    }

    @Override public void onFilesDrop(List<Path> files) {
        if (menu == null && files.size() == 1 && textureActions != 0 && current(panel))
            new TextureScreen(this, panel).offer(files.get(0).toFile());
    }

    private Runnable save(boolean skin) {
        byte[] bytes = preview.source(panel, skin);
        if (bytes == null) return null;
        ClientAccount row = panel.account();
        return () -> export.saveAs(minecraft, () -> bytes, panel.name(), skin ? TextureType.SKIN : TextureType.CAPE,
            () -> minecraft.screen == this && row == panel.account(), directory, drawing::message);
    }

    private void menu() {
        menu = new ManagerMenu(width, height, panel.menuX(), panel.menuY(), font::width,
            () -> menu = null, () -> Util.getPlatform().openFile(store.configDir), SettingsScreen.openFrom(this),
            () -> PopupScreen.showOver(this, new CapeScreen(this, panel)), save(true), save(false));
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (menu == null) {
            if (button == 0 && panel.scrollbar(Scrollbar.Event.PRESS, (int) x, (int) y, this::rebuild)) return true;
            return super.mouseClicked(x, y, button);
        }
        menu.mouseClicked((int) x, (int) y, button);
        return true;
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (button == 0 && panel.scrollbar(Scrollbar.Event.DRAG, (int) x, (int) y, this::rebuild)) return true;
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (button == 0 && panel.scrollbar(Scrollbar.Event.RELEASE, (int) x, (int) y, this::rebuild)) return true;
        return super.mouseReleased(x, y, button);
    }

    private void login(boolean reauth) {
        if (!loginAvailable) return;
        if (panel.provider() == null || !panel.current(store.registry.getProvider(panel.providerName()))) {
            reopen(panel.providerName(), -1);
            return;
        }
        String name = panel.providerName();
        String user = reauth && panel.account() != null ? panel.name() : "";
        LongConsumer done = id -> reopen(name, id);
        if (panel.offline()) {
            PopupScreen.showOver(this, new SignInScreen(this, name, null, user,
                new AccountLogins(store.manager), done, false));
        } else if (destination != null) {
            ClientAccounts.openLogin(this, destination, user, done);
        }
    }

    private void activate(int id) {
        if (panel.select(id)) rebuild();
        else if (id == DONE) onClose();
        else if (id == MENU) menu();
        else if (id == TRUST) reopen(panel.providerName(), panel.accountId());
        else if (id == TOGGLE_CAPE) {
            preview.cycle();
            rebuild();
        } else if (id >= SET_SKIN && id <= REMOVE_CAPE) texture(id);
        else if (id == ADD) PopupScreen.showOver(this, new ProviderScreen(this, null));
        else if (id >= SETTINGS) PopupScreen.showOver(this, new ProviderScreen(this, panel.providerAt(id)));
        else if (id == LOGIN || id == REAUTH) login(id == REAUTH);
        else if (id == REGISTER && visibleActions.canRegister() && destination != null) {
            if (!panel.current(store.registry.getProvider(panel.providerName()))) reopen(panel.providerName(), -1);
            else PopupScreen.showOver(this, new RegistrationScreen(this, panel, destination, visibleActions));
        } else if (id == CREDENTIALS && visibleActions.canManageCredentials()) {
            if (!current(panel)) reopen(panel.providerName(), -1);
            else CredentialsScreen.open(this, panel, visibleActions);
        } else if (id == REMOVE) removeAccount(panel);
        else if (id == UUID || id == FINGERPRINT) {
            String value = id == UUID ? panel.account().getProfileUuid().toString() : panel.provider().getPublicKeyFingerprint();
            if (value != null) {
                minecraft.keyboardHandler.setClipboard(value);
                drawing.copied(id);
            }
        }
    }

    private void removeAccount(ManagerPanel subject) {
        String provider = subject.providerName();
        PopupScreen.showOver(this, new FormScreen(get(RemoveAccountPopup.TITLE, subject.name())) {
            @Override protected RemoveAccountPopup form() {
                return new RemoveAccountPopup(this, subject.account(), minecraft,
                    id -> store == ClientAccounts.store() && subject.current(store.registry.getProvider(provider))
                        ? store.manager.getAccount(id) : null,
                    store.manager::removeAccount, () -> PopupScreen.returnTo(ManagerScreen.this),
                    () -> reopen(provider, -1));
            }
        });
    }

    @Override public boolean mouseScrolled(double x, double y, double delta) {
        if (menu != null) return true;
        if (!panel.scroll((int) x, (int) y, -(int) Math.signum(delta))) return false;
        rebuild();
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (menu != null) {
            switch (key) {
                case GLFW.GLFW_KEY_ESCAPE -> menu = null;
                case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> menu.enter();
                case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN -> menu.move(key == GLFW.GLFW_KEY_UP ? -1 : 1);
            }
            return true;
        }
        Move move = switch (key) {
            case GLFW.GLFW_KEY_TAB -> Move.TAB;
            case GLFW.GLFW_KEY_LEFT -> Move.LEFT;
            case GLFW.GLFW_KEY_RIGHT -> Move.RIGHT;
            case GLFW.GLFW_KEY_UP -> Move.UP;
            case GLFW.GLFW_KEY_DOWN -> Move.DOWN;
            case GLFW.GLFW_KEY_PAGE_UP -> Move.PREVIOUS;
            case GLFW.GLFW_KEY_PAGE_DOWN -> Move.NEXT;
            case GLFW.GLFW_KEY_HOME -> Move.FIRST;
            case GLFW.GLFW_KEY_END -> Move.LAST;
            default -> null;
        };
        if (move != null) {
            panel.move(move);
            rebuild();
        } else if (key == GLFW.GLFW_KEY_DELETE && panel.focusAccounts && panel.account() != null) activate(REMOVE);
        else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) login(panel.focusAccounts && !panel.offline());
        else return super.keyPressed(key, scan, mods);
        return true;
    }

    @Override public void render(GuiGraphics g, int x, int y, float tick) {
        if (minecraft.level == null) PopupScreen.PANORAMA.render(tick, 1);
        drawing.g = g;
        try {
            boolean active = minecraft.screen == this && menu == null;
            int mx = active ? x : -10000, my = active ? y : -10000;
            drawing.draw(panel, width, height, minecraft.level == null, mx, my, LOGO_HINT);
            super.render(g, mx, my, tick);
            if (menu != null) {
                g.pose().pushPose();
                g.pose().translate(0, 0, 250);
                drawing.menu(menu, x, y);
                g.pose().popPose();
            } else if (drawing.tooltip() != null) setTooltipForNextRenderPass(Component.literal(drawing.tooltip()));
        } finally {
            drawing.g = null;
        }
    }

    private final class Drawing extends ManagerView {
        private final GuiIcons icons = new GuiIcons();
        private GuiGraphics g;

        @Override public void fill(int x, int y, int right, int bottom, int color) {
            g.fill(x, y, right, bottom, color);
        }
        @Override protected void gradient(int x, int y, int right, int bottom, int start, int end) {
            g.fillGradient(x, y, right, bottom, start, end);
        }
        @Override protected int measure(String value) { return font.width(value); }
        @Override protected String truncate(String value, int width) { return font.plainSubstrByWidth(value, width); }
        @Override protected void text(String value, int x, int y, float scale, int color) {
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            g.pose().scale(scale, scale, 1);
            g.drawString(font, value, 0, 0, color, false);
            g.pose().popPose();
        }
        @Override public void icon(String path, int x, int y, int w, int h, int color) {
            icons.draw(g, path, x, y, w, h, color);
        }
        @Override protected void action(AccountActionIcon icon, int x, int y, int color) {
            GuiIcons.blit(g, ACTIONS, x, y, AccountActionIcon.SIZE, AccountActionIcon.SIZE, icon.u, AccountActionIcon.SHEET_WIDTH, color);
        }
        @Override protected int accent() { return 0xFF94E4D3; }
        @Override protected AccountStatus status(ClientAccount account) {
            var live = store.manager.getAccountStatus(account.getId());
            return live == null ? account.getStatus() : live;
        }
        @Override protected void face(ClientAccount row, int x, int y, int size) {
            preview.face(g, row, panel.provider(), x, y, size);
        }
        @Override protected boolean preview(int x, int y, int w, int h, int mx, int my) {
            return preview.draw(g, panel, x, y, w, h, mx, my);
        }
    }

    private final class Entry extends Button {
        private final Control item;

        Entry(Control item) {
            super(item.x, item.y, item.width, item.height, Component.literal(item.title), b -> activate(item.id),
                supplier -> supplier.get());
            this.item = item;
            active = item.enabled;
        }

        @Override public void renderWidget(GuiGraphics g, int mx, int my, float tick) {
            drawing.control(panel, item, isHovered());
        }
    }
}
