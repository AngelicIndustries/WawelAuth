package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.ManagerPanel.*;
import static industries.angelic.wawelauth.client.gui.PopupPalette.*;
import static net.minecraft.client.resources.language.I18n.get;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.function.LongConsumer;

import com.mojang.blaze3d.systems.RenderSystem;
import industries.angelic.wawelauth.client.gui.AccountActionIcon;
import industries.angelic.wawelauth.client.gui.ManagerPanel;
import industries.angelic.wawelauth.client.gui.RemoveAccountPopup;
import industries.angelic.wawelauth.client.gui.Scrollbar;
import net.minecraftforge.fml.ModList;
import industries.angelic.wawelauth.client.gui.ManagerMenu;
import industries.angelic.wawelauth.client.gui.TextureEditor;
import industries.angelic.wawelauth.client.gui.TextureFileDialogs;
import industries.angelic.wawelauth.client.gui.TextureSave;
import industries.angelic.wawelauth.wawelcore.data.TextureType;
import industries.angelic.wawelauth.client.gui.StatusColors;
import industries.angelic.wawelauth.wawelclient.AccountActionQuery;
import industries.angelic.wawelauth.wawelclient.AccountLogins;
import industries.angelic.wawelauth.wawelclient.AccountSelection;
import industries.angelic.wawelauth.wawelclient.AccountStore;
import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.oauth.ProviderOAuthClients;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.renderer.CubeMap;
import net.minecraft.client.renderer.PanoramaRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/** Forge widgets and rendering for the shared WA panel. Browsing never binds an account. */
@Mod.EventBusSubscriber(modid = "wawelauth", value = Dist.CLIENT)
public final class ManagerScreen extends Screen {
    private static final ResourceLocation DRAGON = icon("logo_dragon_outline.png");
    private static final String LOGO_HINT = "Wawel Auth v" + ModList.get().getModContainerById("wawelauth")
        .orElseThrow().getModInfo().getVersion();
    private static final ResourceLocation LOGO = icon("textures/gui/logo_2_outline.png");
    private static final ResourceLocation GEAR = icon("textures/gui/gears-sodium.png");
    static final ResourceLocation ACTIONS = icon("textures/" + AccountActionIcon.PATH + ".png");
    private static final PanoramaRenderer PANORAMA = new PanoramaRenderer(
        new CubeMap(ResourceLocation.fromNamespaceAndPath("minecraft", "textures/gui/title/background/panorama")));

    private final Screen parent;
    private final AccountStore store = ClientAccounts.store();
    private final ManagerPreview preview = new ManagerPreview();
    private ManagerPanel panel;
    private TrustedProvider destination;
    private final AccountActionQuery actions = new AccountActionQuery();
    private AccountActions visibleActions;
    private boolean loginAvailable;
    private long copiedUntil;
    private String notice, fileStatus;
    private final TextureSave export = new TextureSave();
    private ManagerMenu menu;
    private File directory;
    private int textureActions;
    private ClientAccount lastQuery;

    static ResourceLocation icon(String path) {
        return ResourceLocation.fromNamespaceAndPath("wawelauth", path);
    }

    @SubscribeEvent
    public static void addManagerButton(ScreenEvent.Init.Post event) {
        var screen = event.getScreen();
        if (screen instanceof SelectWorldScreen || screen instanceof JoinMultiplayerScreen) event.addListener(logo(screen));
    }

    private static Button logo(Screen parent) {
        var title = Component.translatable(COMMON + "manage_accounts");
        var logo = Button.builder(title, b -> parent.getMinecraft().setScreen(new ManagerScreen(parent, null)))
            .bounds(parent.width - 25, 5, 20, 20).build(builder -> new Button(builder) {
                @Override public void renderWidget(GuiGraphics g, int x, int y, float tick) {
                    g.blit(DRAGON, getX(), getY(), 0, 0, 20, 20, 20, 20);
                    if (isHoveredOrFocused()) g.renderOutline(getX() - 1, getY() - 1, 22, 22, TEXT_PRIMARY);
                }
            });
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
        panel = new ManagerPanel(store.registry.listProviders(), store.manager.listAccounts(), null, provider, id);
        notice = null;
    }

    void providerClosed(String original, String name, Screen next) {
        boolean selected = original.equals(panel.providerName());
        refresh(selected ? name : panel.providerName(), selected && name == null ? -1 : panel.accountId());
        minecraft.setScreen(next);
    }

    void reopen(String provider, long id) {
        refresh(provider, id);
        if (minecraft.screen != this) minecraft.setScreen(this);
        else rebuildWidgets();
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
        minecraft.setScreen(parent);
    }

    private void rebuild() {
        clearWidgets();
        menu = null;
        if (lastQuery != panel.account()) {
            lastQuery = panel.account();
            fileStatus = null;
            if (lastQuery != null && lastQuery.getProfileUuid() != null && !panel.offline()
                && !BuiltinProviders.isMojangProvider(panel.providerName()))
                store.manager.refreshUploadSupport(panel.accountId());
        }
        textureActions = rights();
        action(MENU, panel.detailsX + 3, panel.previewBottom - 19, ACTION, MANAGER + "menu", "textures/gui/menu.png");
        for (var item : TextureEditor.actions(panel, textureActions))
            action(item.id, item.x, item.y, 24, item.key, item.image);
        copiedUntil = 0;
        destination = ClientAccounts.providers().stream().filter(p -> p.name().equals(panel.providerName()))
            .findFirst().orElse(null);
        var oauth = ProviderOAuthClients.resolve(panel.providerName());
        loginAvailable = panel.offline() || destination != null && (oauth == null || oauth.matchesRoot(destination.apiRoot()));
        visibleActions = accountActions();
        for (var control : panel.controls(visibleActions, loginAvailable, false)) {
            addRenderableWidget(new Entry(control));
        }
        if (panel.account() != null) {
            var mode = preview.mode;
            var image = icon(mode.icon());
            var title = Component.translatable(mode.translationKey());
            var toggle = Button.builder(title, b -> {
                preview.cycle();
                rebuild();
            }).bounds(panel.right - 25, panel.previewBottom - 25, 22, 22).build(builder -> new Button(builder) {
                @Override public void renderWidget(GuiGraphics g, int x, int y, float tick) {
                    if (isHovered()) g.fill(getX(), getY(), getX() + 22, getY() + 22, BUTTON_HOVER);
                    g.blit(image, getX() + 2, getY() + 2, 0, 0, 18, 18, 18, 18);
                }
            });
            toggle.setTooltip(Tooltip.create(title));
            addRenderableWidget(toggle);
        }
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

    private void action(int id, int x, int y, int size, String key, String path) {
        var title = Component.translatable(key);
        var image = icon(path);
        var button = Button.builder(title, b -> activate(id)).bounds(x, y, size, size).build(builder -> new Button(builder) {
            @Override public void renderWidget(GuiGraphics g, int mx, int my, float tick) {
                boolean hover = isHovered();
                g.fill(x, y, x + size, y + size, hover ? BUTTON_HOVER : BUTTON_IDLE);
                if (id == MENU) g.blit(image, x + 2, y + 2, 0, 0, 12, 12, 12, 12);
                else {
                    float tint = hover ? 1f : .72f;
                    RenderSystem.setShaderColor(tint, tint, tint, 1);
                    g.blit(image, x + 8, y + 4, 0, 0, 8, 16, 8, 16);
                    if (id >= RESET_SKIN) {
                        RenderSystem.setShaderColor(1, .25f, .25f, .65f);
                        RenderSystem.enableBlend();
                        g.blit(image, x + 8, y + 4, 0, 0, 8, 16, 8, 16);
                        RenderSystem.disableBlend();
                    }
                    RenderSystem.setShaderColor(1, 1, 1, 1);
                }
            }
        });
        button.setTooltip(Tooltip.create(title));
        addRenderableWidget(button);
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
            }, error -> fileStatus = error);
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
            () -> minecraft.screen == this && row == panel.account(), directory, message -> fileStatus = message);
    }

    private void menu() {
        menu = new ManagerMenu(width, height, panel.detailsX + 3, panel.previewBottom - 19, font::width,
            () -> menu = null, () -> Util.getPlatform().openFile(store.dataDir), SettingsScreen.openFrom(this),
            () -> minecraft.setScreen(new CapeScreen(this, panel)), save(true), save(false));
    }

    private void drawMenu(GuiGraphics g, int mx, int my) {
        var m = menu;
        int x = m.x, y = m.y, w = m.width;
        int selected = m.selected(mx, my);
        g.pose().pushPose();
        g.pose().translate(0, 0, 250);
        g.fill(x, y, x + w, y + m.height, SURFACE);
        g.renderOutline(x, y, w, m.height, BORDER);
        int divider = m.top(ManagerMenu.SAVE_START) - 3;
        g.fill(x + 4, divider, x + w - 4, divider + 1, 0x40ffffff);
        for (int i = 0; i < m.entries.length; i++) {
            var entry = m.entries[i];
            int top = m.top(i);
            boolean enabled = entry.action != null;
            if (i == selected && enabled) g.fill(x + 2, top, x + w - 2, top + 16, ManagerMenu.HOVER);
            g.blit(icon(entry.icon), x + 6, top + 2, 0, 0, 12, 12, 12, 12);
            if (!enabled) g.fill(x + 6, top + 2, x + 18, top + 14, 0x99000000);
            g.drawString(font, fit(entry.label, w - 25), x + 23, top + 4, enabled ? TEXT_PRIMARY : TEXT_SECONDARY, false);
        }
        g.pose().popPose();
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
            minecraft.setScreen(new SignInScreen(this, name, null, user,
                new AccountLogins(store.manager), done, false));
        } else if (destination != null) {
            ClientAccounts.openLogin(this, destination, user, done);
        }
    }

    private void activate(int id) {
        if (panel.select(id)) rebuild();
        else if (id == DONE) onClose();
        else if (id == MENU) menu();
        else if (id >= SET_SKIN && id <= REMOVE_CAPE) texture(id);
        else if (id == ADD) minecraft.setScreen(new ProviderScreen(this, null));
        else if (id >= SETTINGS) minecraft.setScreen(new ProviderScreen(this, panel.providerAt(id)));
        else if (id == LOGIN || id == REAUTH) login(id == REAUTH);
        else if (id == REGISTER && visibleActions.canRegister() && destination != null) {
            if (!panel.current(store.registry.getProvider(panel.providerName()))) reopen(panel.providerName(), -1);
            else minecraft.setScreen(new RegistrationScreen(this, panel, destination, visibleActions));
        } else if (id == CREDENTIALS && visibleActions.canManageCredentials()) {
            if (!current(panel)) reopen(panel.providerName(), -1);
            else CredentialsScreen.open(this, panel, visibleActions);
        } else if (id == REMOVE) removeAccount(panel);
        else if (id == UUID || id == FINGERPRINT) {
            String value = id == UUID ? panel.account().getProfileUuid().toString() : panel.provider().getPublicKeyFingerprint();
            if (value != null) {
                minecraft.keyboardHandler.setClipboard(value);
                copiedUntil = Util.getMillis() + 1600;
            }
        }
    }

    private void removeAccount(ManagerPanel subject) {
        String provider = subject.providerName();
        minecraft.setScreen(new FormScreen(get(RemoveAccountPopup.TITLE, subject.name())) {
            @Override protected RemoveAccountPopup form() {
                return new RemoveAccountPopup(this, subject.account(), minecraft,
                    id -> store == ClientAccounts.store() && subject.current(store.registry.getProvider(provider))
                        ? store.manager.getAccount(id) : null,
                    store.manager::removeAccount, () -> minecraft.setScreen(ManagerScreen.this),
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

    private AccountStatus status(ClientAccount account) {
        var live = store.manager.getAccountStatus(account.getId());
        return live == null ? account.getStatus() : live;
    }

    private String fit(String value, int w) {
        return font.width(value) <= w ? value : font.plainSubstrByWidth(value, w - font.width("...")) + "...";
    }

    private void text(GuiGraphics g, String text, int x, int y, float scale, int color) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, text, 0, 0, color, false);
        g.pose().popPose();
    }

    private void sidebar(GuiGraphics g, String key, int y, int rows) {
        int x = panel.left, h = rows * ROW;
        text(g, get(MANAGER + key), x, y - 11, 1, THEME_LIGHTER);
        g.fillGradient(x, y, x + SIDE, y + h, STRIP_TOP, STRIP_BOTTOM);
    }

    @Override public void render(GuiGraphics g, int x, int y, float tick) {
        if (minecraft.level == null) {
            PANORAMA.render(tick, 1);
            g.fillGradient(0, 0, width, height, 0x80FFFFFF, 0x00FFFFFF);
            g.fillGradient(0, 0, width, height, 0x00000000, 0x80000000);
        }
        g.fillGradient(0, 0, width, height, STRIP_TOP, STRIP_BOTTOM);
        sidebar(g, "providers", panel.providersY, PROVIDER_ROWS);
        sidebar(g, "accounts", panel.accountsY, ACCOUNT_ROWS);
        panel.providersBar.draw(g::fill, panel.providerOffset);
        panel.accountsBar.draw(g::fill, panel.accountOffset);
        int left = panel.detailsX, span = panel.right - left;
        g.fill(left, panel.providersY, panel.right, panel.previewBottom, 0x50000000);
        g.blit(LOGO, panel.logoX(), panel.logoY(), 0, 0, 24, 24, 24, 24);
        var account = panel.account();
        text(g, fit(account == null ? get(COMMON + "no_account_selected") : panel.name(), span), left,
            panel.previewBottom + 8, 1, TEXT_PRIMARY);
        if (account != null) {
            preview.draw(g, panel, x, y);
            if (account.getProfileUuid() == null)
                text(g, get(MANAGER + "no_profile_bound"), left, panel.accountsY + 1, .8f, TEXT_SECONDARY);
            if (!panel.offline()) {
                var state = status(account);
                text(g, get(MANAGER + "status_line", StatusColors.getLabel(state)), left, panel.accountsY + 11,
                    .8f, StatusColors.getColor(state));
            }
        }
        notice = menu == null && panel.overLogo(x, y) ? LOGO_HINT : null;
        if (fileStatus != null) text(g, fit(fileStatus, span), left, panel.bottom - 30, .8f, TEXT_SECONDARY);
        super.render(g, menu == null ? x : -1, menu == null ? y : -1, tick);
        if (menu != null) drawMenu(g, x, y);
        if (notice != null) setTooltipForNextRenderPass(Component.literal(notice));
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
            int x = item.x, y = item.y, w = item.width, h = item.height, id = item.id;
            boolean over = active && isHovered();
            String title = item.title;
            if (over) notice = title;
            if (id == UUID) {
                String uuid = font.width(title) * .8f <= w ? title : title.substring(0, 8) + "..." + title.substring(24);
                text(g, uuid, x, y + 1, .8f, over ? THEME_LIGHTER : TEXT_SECONDARY);
                if (over) notice = get(COMMON + (copiedUntil > Util.getMillis() ? "copied" : "click_to_copy"));
            } else if (id >= ACCOUNT || id >= PROVIDER && id < SETTINGS) {
                boolean account = id >= ACCOUNT;
                boolean selected = account ? panel.accountAt(id) == panel.account() : panel.providerAt(id) == panel.provider();
                g.fill(x, y, x + w, y + h, selected ? 0x78000000 : over ? 0xE0000000 : 0x30000000);
                if (selected) g.fill(x + w - 3, y, x + w, y + h, 0xFF94E4D3);
                int color = selected || over ? THEME_LIGHTER : TEXT_SECONDARY;
                if (account) {
                    var row = panel.accountAt(id);
                    var state = status(row);
                    preview.face(g, row, panel.provider(), x + 2, y + 3);
                    g.fill(x + 13, y + 3, x + 21, y + 11, 0xB0000000);
                    g.fill(x + 14, y + 4, x + 20, y + 10, StatusColors.getColor(state));
                    text(g, fit(title, w - 27), x + 24, y + 3, 1, color);
                    if (over) notice += "\n" + StatusColors.getLabel(state);
                } else {
                    boolean builtin = BuiltinProviders.isBuiltinProvider(panel.providerAt(id).getName());
                    String label = fit(title, Math.min(84, w - (builtin ? 15 : 5)));
                    int start = x + (w - font.width(label) - (builtin ? 13 : 0)) / 2;
                    text(g, label, start, y + 3, 1, color);
                    if (builtin) {
                        int mark = start + font.width(label) + 5;
                        g.fill(mark, y + 6, mark + 1, y + 8, color);
                        g.fill(mark + 1, y + 7, mark + 2, y + 9, color);
                        g.fill(mark + 2, y + 6, mark + 3, y + 8, color);
                        g.fill(mark + 3, y + 5, mark + 4, y + 7, color);
                    }
                }
            } else if (id >= SETTINGS) {
                if (over) g.fill(x, y, x + w, y + h, BUTTON_HOVER);
                if (!active) RenderSystem.setShaderColor(.46f, .46f, .46f, 1);
                g.blit(GEAR, x + 2, y + 2, 0, 0, 10, 10, 10, 10);
                RenderSystem.setShaderColor(1, 1, 1, 1);
            } else {
                g.fill(x, y, x + w, y + h, id == DONE ? over ? SELECTED_HOVER : SELECTED
                    : over ? BUTTON_HOVER : BUTTON_IDLE);
                if (item.icon != null) {
                    if (id == REMOVE) RenderSystem.setShaderColor(over ? 1 : .85f, .27f, .27f, 1);
                    g.blit(ACTIONS, x + 2, y + 2, item.icon.u, 0, AccountActionIcon.SIZE, AccountActionIcon.SIZE,
                        AccountActionIcon.SHEET_WIDTH, AccountActionIcon.SIZE);
                    RenderSystem.setShaderColor(1, 1, 1, 1);
                    if (over && id == FINGERPRINT) notice += "\n" + panel.provider().getPublicKeyFingerprint();
                } else {
                    float scale = id == LOCAL ? .8f : 1;
                    String label = fit(title, (int) ((w - 4) / scale));
                    text(g, label, x + (int) (w - font.width(label) * scale) / 2, y + (h - (int) (8 * scale)) / 2,
                        scale, over ? TEXT_PRIMARY : TEXT_BUTTON_IDLE);
                    if (over && label.equals(title)) notice = null;
                }
            }
        }
    }
}
