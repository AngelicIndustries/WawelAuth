package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.client.gui.ManagerPanel.*;

import java.io.File;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.Config;
import industries.angelic.wawelauth.Tags;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.wawelclient.AccountActionQuery;
import industries.angelic.wawelauth.wawelclient.AccountLogins;
import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.IServerDataExt;
import industries.angelic.wawelauth.wawelclient.ServerBindingPersistence;
import industries.angelic.wawelauth.wawelclient.ServerCapabilities;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;
import industries.angelic.wawelauth.wawelcore.data.TextureType;

/** The account manager's standalone 1.7.10 view. Selection never changes the active game session. */
@SideOnly(Side.CLIENT)
final class StandaloneAccountManagerScreen extends ScrollableScreen {

    private final Drawing drawing = new Drawing();
    private final GuiScreen parent;
    private final AccountActionQuery actions = new AccountActionQuery();
    private final WawelClient client = WawelClient.instance();
    private StandaloneManagerSelection selection;
    private ManagerPanel panel;
    private ManagerMenu menu;
    private File textureDirectory;
    private AccountActions visibleActions;

    private ClientAccount lastTextureQuery;
    private int textureActions;
    private StandaloneManagerTexture skin, cape;
    private final StandaloneManagerPreview playerPreview = new StandaloneManagerPreview();
    private int textureTick;

    StandaloneAccountManagerScreen(GuiScreen parent, String providerName, long accountId) {
        this.parent = parent;
        refresh(providerName, accountId);
    }

    private void refresh(String providerName, long accountId) {
        Minecraft game = Minecraft.getMinecraft();
        ServerData server = game.func_147104_D();
        String connected = null;
        if (game.theWorld != null && server instanceof IServerDataExt) {
            ServerCapabilities caps = ((IServerDataExt) server).getWawelCapabilities();
            if (AccountNavigator.localAuthAvailable(caps)) {
                ClientProvider local = client.getLocalAuthProviderResolver()
                    .findExisting(caps);
                if (local != null) connected = local.getName();
            }
        }
        panel = new ManagerPanel(
            client.getProviderRegistry()
                .listProviders(),
            client.getAccountManager()
                .listAccounts(),
            connected,
            providerName,
            accountId);
        selection = panel.selection;
        panel.resize(width, height);
    }

    @Override
    public void initGui() {
        menu = null;
        panel.resize(width, height);
        reveal();
    }

    private void reveal() {
        drawing.clearCopyHint();
        if (selection.account != lastTextureQuery) {
            lastTextureQuery = selection.account;
            drawing.message(null);
            skin = cape = null;
            refreshExports();
            if (lastTextureQuery != null && lastTextureQuery.getProfileUuid() != null
                && !BuiltinProviders.isOfflineProvider(selection.providerName())
                && !BuiltinProviders.isMojangProvider(selection.providerName())) {
                client.getAccountManager()
                    .refreshUploadSupport(lastTextureQuery.getId());
            }
        }
        rebuild();
    }

    private boolean refreshExports() {
        if (selection.account == null) return false;
        boolean hadSkin = skin != null, hadCape = cape != null;
        if (!hadSkin) skin = StandaloneManagerTexture.capture(selection.provider, selection.account, TextureType.SKIN);
        if (!hadCape) cape = StandaloneManagerTexture.capture(selection.provider, selection.account, TextureType.CAPE);
        return hadSkin != (skin != null) || hadCape != (cape != null);
    }

    private int allowedTextures() {
        return TextureEditor.allowedActions(client.getAccountManager(), selection.provider, selection.account);
    }

    private void rebuild() {
        buttonList.clear();
        visibleActions = actions.current(selection.provider);
        textureActions = allowedTextures();
        for (Control item : panel.controls(visibleActions, true, playerPreview.mode(), textureActions))
            buttonList.add(new Entry(item));
    }

    @Override
    public void updateScreen() {
        actions.update(selection.provider, client.getAccountManager()::probeAccountActions);
        boolean changed = ++textureTick % 20 == 0 && refreshExports();
        if (changed || visibleActions != actions.current(selection.provider) || textureActions != allowedTextures())
            rebuild();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float ticks) {
        PopupFrame.managerBackground(this);
        int x = menu == null ? mouseX : -10000, y = menu == null ? mouseY : -10000;
        drawing.draw(panel, width, height, mc.theWorld == null, x, y, WawelAuth.MODNAME + " v" + Tags.VERSION);
        super.drawScreen(x, y, ticks);
        if (menu != null) {
            drawing.menu(menu, mouseX, mouseY);
            return;
        }
        String tooltip = drawing.tooltip();
        if (tooltip != null) {
            // Development builds can have a long, unbroken version string.
            int limit = panel.overLogo(mouseX, mouseY) ? width - 32 : Math.min(232, width - 32);
            List<String> lines = fontRendererObj.listFormattedStringToWidth(tooltip, limit);
            int longest = 0;
            for (String line : lines) longest = Math.max(longest, fontRendererObj.getStringWidth(line));
            int anchor = mouseX + longest + 18 > width ? Math.max(mouseX, longest + 23) : mouseX;
            drawHoveringText(lines, anchor, mouseY, fontRendererObj);
        }
    }

    private final class Drawing extends ManagerView {

        private final java.util.Map<String, ResourceLocation> icons = new java.util.HashMap<>();

        @Override
        public void fill(int x, int y, int right, int bottom, int color) {
            Gui.drawRect(x, y, right, bottom, color);
        }

        @Override
        protected void gradient(int x, int y, int right, int bottom, int start, int end) {
            drawGradientRect(x, y, right, bottom, start, end);
        }

        @Override
        protected int measure(String value) {
            return fontRendererObj.getStringWidth(value);
        }

        @Override
        protected String truncate(String value, int width) {
            return fontRendererObj.trimStringToWidth(value, width);
        }

        @Override
        protected void text(String value, int x, int y, float scale, int color) {
            PopupFrame.text(value, x, y, scale, color);
        }

        @Override
        public void icon(String path, int x, int y, int w, int h, int color) {
            PopupFrame
                .texture(icons.computeIfAbsent(path, key -> new ResourceLocation("wawelauth", key)), x, y, w, h, color);
        }

        @Override
        protected void action(AccountActionIcon icon, int x, int y, int color) {
            LegacyActionIcons.draw(icon, mc, x, y, color);
        }

        @Override
        protected int accent() {
            return PopupFrame.accent();
        }

        @Override
        protected AccountStatus status(ClientAccount row) {
            AccountStatus live = client.getAccountManager()
                .getAccountStatus(row.getId());
            return live == null ? row.getStatus() : live;
        }

        @Override
        protected void face(ClientAccount row, int x, int y, int size) {
            AccountFace.draw(
                StandaloneManagerSelection.name(row),
                row.getProfileUuid(),
                panel.provider(),
                x,
                y,
                size,
                size,
                1f);
        }

        @Override
        protected boolean preview(int x, int y, int w, int h, int mx, int my) {
            playerPreview.draw(client.getTextureResolver(), panel.provider(), panel.account(), x, y, w, h, mx, my);
            return client.getTextureResolver()
                .isLoading(
                    panel.account()
                        .getProfileUuid(),
                    panel.provider());
        }
    }

    private final class Entry extends GuiButton {

        private final Control item;

        Entry(Control item) {
            super(item.id, item.x, item.y, item.width, item.height, item.title);
            this.item = item;
            enabled = item.enabled;
        }

        @Override
        public void drawButton(Minecraft game, int mx, int my) {
            field_146123_n = mousePressed(game, mx, my);
            drawing.control(panel, item, field_146123_n);
        }
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (menu != null) menu.mouseClicked(x, y, button);
        else super.mouseClicked(x, y, button);
    }

    @Override
    protected boolean scrollbar(Scrollbar.Event event, int x, int y) {
        return panel.scrollbar(event, x, y, this::rebuild);
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int move = -Integer.signum(Mouse.getEventDWheel());
        if (menu != null || move == 0 || mc.currentScreen != this) return;
        int x = Mouse.getEventX() * width / mc.displayWidth;
        int y = height - Mouse.getEventY() * height / mc.displayHeight - 1;
        if (panel.scroll(x, y, move)) rebuild();
    }

    private void back() {
        // Leaving a picker cancels its selection snapshot. Account edits may also change its rows.
        mc.displayGuiScreen(parent instanceof VanillaAccountPickerScreen picker ? picker.refreshed() : parent);
    }

    @Override
    protected void keyTyped(char typed, int key) {
        if (menu != null) {
            if (key == Keyboard.KEY_ESCAPE) menu = null;
            else if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) menu.enter();
            else if (key == Keyboard.KEY_UP || key == Keyboard.KEY_DOWN) menu.move(key == Keyboard.KEY_UP ? -1 : 1);
            return;
        }
        if (key == Keyboard.KEY_ESCAPE) {
            back();
            return;
        }
        if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
            if (selection.provider != null)
                login(null, panel.focusAccounts && !BuiltinProviders.isOfflineProvider(selection.providerName()));
            return;
        }
        if (key == Keyboard.KEY_DELETE && panel.focusAccounts && selection.account != null) {
            mc.displayGuiScreen(new RemoveConfirmation());
            return;
        }
        ManagerPanel.Move move = switch (key) {
            case Keyboard.KEY_TAB -> Move.TAB;
            case Keyboard.KEY_LEFT -> Move.LEFT;
            case Keyboard.KEY_RIGHT -> Move.RIGHT;
            case Keyboard.KEY_UP -> Move.UP;
            case Keyboard.KEY_DOWN -> Move.DOWN;
            case Keyboard.KEY_PRIOR -> Move.PREVIOUS;
            case Keyboard.KEY_NEXT -> Move.NEXT;
            case Keyboard.KEY_HOME -> Move.FIRST;
            case Keyboard.KEY_END -> Move.LAST;
            default -> null;
        };
        if (move != null) {
            panel.move(move);
            reveal();
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        int id = button.id;
        if (panel.select(id)) {
            reveal();
        } else if (id >= SETTINGS || id == ADD) {
            ClientProvider subject = id == ADD ? null : panel.providerAt(id);
            AccountNavigator.openProviderForm(parent, subject, selection.providerName(), selection.accountId());
        } else if (id == DONE) back();
        else if (id == TRUST) {
            actions.invalidate();
            refresh(selection.providerName(), selection.accountId());
            reveal();
        } else if (id == UUID || id == FINGERPRINT) {
            setClipboardString(
                id == UUID ? selection.account.getProfileUuid()
                    .toString() : selection.provider.getPublicKeyFingerprint());
            drawing.copied(id);
        } else if (id == LOGIN || id == REAUTH) login(null, id == REAUTH);
        else if (id == REGISTER) register();
        else if (id == CREDENTIALS) StandaloneCredentials.open(panel, visibleActions, currentProvider(), this::reopen);
        else if (id == MENU) {
            menu = new ManagerMenu(
                width,
                height,
                panel.menuX(),
                panel.menuY(),
                fontRendererObj::getStringWidth,
                () -> menu = null,
                () -> DesktopFilePicker.openFolder(Config.getConfigDir()),
                () -> mc.displayGuiScreen(GuiFactory.forAccountManager(this)),
                this::openCapeCreator,
                skin == null ? null : () -> saveTexture(true),
                cape == null ? null : () -> saveTexture(false));
        } else if (id >= SET_SKIN && id <= REMOVE_CAPE) {
            ClientAccount subject = selection.account;
            StandaloneTextureScreen editor = new StandaloneTextureScreen(
                selection.provider,
                subject,
                () -> reopen(subject.getId()));
            if (id >= RESET_SKIN) {
                editor.confirmReset(id == RESET_SKIN ? TextureType.SKIN : TextureType.CAPE);
                return;
            }
            boolean skin = id == SET_SKIN;
            String title = GuiText.tr(MANAGER + "select_texture_image", GuiText.tr(MANAGER + (skin ? "skin" : "cape")));
            File directory = textureDirectory;
            TextureFileDialogs.show(
                mc::func_152344_a,
                () -> mc.currentScreen == this,
                () -> TextureFileDialogs.pickTexture(title, directory, skin),
                file -> {
                    if (subject != selection.account) return;
                    textureDirectory = file.getParentFile();
                    editor.selected(skin ? TextureType.SKIN : TextureType.CAPE, file);
                },
                drawing::message);
        } else if (id == TOGGLE_CAPE) {
            playerPreview.cycle();
            rebuild();
        } else if (id == REMOVE) mc.displayGuiScreen(new RemoveConfirmation());
    }

    private void openCapeCreator() {
        long id = selection.accountId();
        mc.displayGuiScreen(new StandaloneCapeCreator(this, selection.provider, selection.account, () -> reopen(id)));
    }

    private void saveTexture(boolean saveSkin) {
        ClientAccount subject = selection.account;
        StandaloneManagerTexture source = saveSkin ? skin : cape;
        source.saveAs(
            this,
            subject.getProfileName(),
            saveSkin ? TextureType.SKIN : TextureType.CAPE,
            () -> subject == selection.account && source == (saveSkin ? skin : cape),
            textureDirectory,
            drawing::message);
    }

    void openTextures(File image) {
        if (allowedTextures() == 0) return;
        long id = selection.accountId();
        StandaloneTextureScreen editor = new StandaloneTextureScreen(
            selection.provider,
            selection.account,
            () -> reopen(id));
        editor.offer(image);
    }

    private void reopen(long id) {
        refresh(selection.providerName(), id);
        mc.displayGuiScreen(this);
    }

    private BooleanSupplier currentProvider() {
        ClientProvider provider = selection.provider;
        return () -> client == WawelClient.instance() && StandaloneManagerSelection.sameProvider(
            provider,
            client.getProviderRegistry()
                .getProvider(provider.getName()));
    }

    private void register() {
        BooleanSupplier current = currentProvider();
        if (!current.getAsBoolean() || !actions.current(selection.provider)
            .canRegister()) {
            reopen(selection.accountId());
            return;
        }
        mc.displayGuiScreen(
            new VanillaRegistrationScreen(
                effectiveProvider(),
                actions.current(selection.provider),
                client.getAccountManager()::register,
                current,
                username -> {
                    if (username != null && current.getAsBoolean()) login(username, false);
                    else reopen(selection.accountId());
                }));
    }

    private ClientProvider effectiveProvider() {
        return client.getProviderRegistry()
            .applyRuntimeOverrides(selection.provider);
    }

    private void login(String registered, boolean reauth) {
        String name = selection.providerName();
        BooleanSupplier current = currentProvider();
        if (!current.getAsBoolean()) {
            reopen(selection.accountId());
            return;
        }
        AccountLogins logins = new AccountLogins(client.getAccountManager());
        Consumer<Long> result = id -> {
            boolean valid = id != null && current.getAsBoolean() && logins.resolve(name, id) != null;
            reopen(valid ? id : selection.accountId());
        };
        mc.displayGuiScreen(
            reauth
                ? VanillaLoginScreen
                    .prefilled(effectiveProvider(), selection.account.getProfileName(), logins, current, result)
                : new VanillaLoginScreen(effectiveProvider(), registered, logins, current, result));
    }

    private final class RemoveConfirmation extends LegacyFormScreen {

        @Override
        protected FormPopup form() {
            var manager = client.getAccountManager();
            BooleanSupplier current = currentProvider();
            return new RemoveAccountPopup(
                this,
                panel.account(),
                task -> mc.func_152344_a(task),
                id -> current.getAsBoolean() ? manager.getAccount(id) : null,
                id -> manager.removeAccount(id)
                    .thenRun(() -> ServerBindingPersistence.clearMissingAccountBindings(manager)),
                () -> mc.displayGuiScreen(StandaloneAccountManagerScreen.this),
                () -> reopen(-1));
        }
    }
}
