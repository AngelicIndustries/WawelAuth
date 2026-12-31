package industries.angelic.wawelauth.client.gui;

import java.io.File;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.angellib.util.FileUtil;
import industries.angelic.wawelauth.Config;
import industries.angelic.wawelauth.client.gui.PopupFrame.ButtonStyle;
import industries.angelic.wawelauth.wawelclient.AccountActionQuery;
import industries.angelic.wawelauth.wawelclient.AccountLogins;
import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.IServerDataExt;
import industries.angelic.wawelauth.wawelclient.LocalAuthProviderResolver;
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
final class StandaloneAccountManagerScreen extends GuiScreen {

    private static final String MANAGER = "wawelauth.gui.account_manager.";
    private static final String COMMON = "wawelauth.gui.common.";

    private static final int DONE = 0, ADD = 1, LOGIN = 2, REGISTER = 3, CLASSIC = 4, REMOVE = 5, REAUTH = 6, LOCAL = 7,
        UUID = 8, CREDENTIALS = 9, MENU = 10, TRUST = 11, FINGERPRINT = 12, TOGGLE_CAPE = 15, SET_SKIN = 16,
        SET_CAPE = 17, RESET_SKIN = 18, REMOVE_CAPE = 19, PROVIDER = 100, SETTINGS = 200, ACCOUNT = 300;
    private static final int ROW = 14, SIDE = 112, PREVIEW_HEIGHT = 101, ACTION = 16;
    private static final int PROVIDER_ROWS = 6, ACCOUNT_ROWS = 7;
    private static final int STRIP_TOP = 0x30000000, STRIP_BOTTOM = 0x78000000;
    private static final ResourceLocation MENU_ICON = new ResourceLocation("wawelauth", "textures/gui/menu.png");
    private static final ResourceLocation SKIN_MODEL = new ResourceLocation(
        "wawelauth",
        "textures/player_model_wide.png");
    private static final ResourceLocation RESET_CAPE = new ResourceLocation(
        "wawelauth",
        "textures/player_model_wide_cape_grey.png");
    private static final ResourceLocation GEAR = new ResourceLocation("wawelauth", "textures/gui/gears-sodium.png");
    private static final ResourceLocation LOGO = new ResourceLocation("wawelauth", "textures/gui/logo_2_outline.png");
    private static final ResourceLocation MODEL = new ResourceLocation(
        "wawelauth",
        "textures/player_model_wide_cape.png");

    private static final ResourceLocation CAPE_ON = new ResourceLocation("wawelauth", "textures/icon_player_cape.png");
    private static final ResourceLocation CAPE_OFF = new ResourceLocation("wawelauth", "textures/icon_player_none.png");

    private final GuiScreen parent;
    private final AccountActionQuery actions = new AccountActionQuery();
    private final WawelClient client = WawelClient.instance();
    private StandaloneManagerSelection selection;
    private int left, right, top, bottom, detailsX, providersY, accountsY, previewBottom;
    private StandaloneManagerMenu menu;
    private File textureDirectory;
    private int providerOffset, accountOffset;
    private boolean focusAccounts;
    private AccountActions visibleActions;

    private String tooltip;
    private long copiedUntil;
    private int copiedId;
    private ClientAccount lastTextureQuery;
    private int textureActions;
    private StandaloneManagerTexture skin, cape;
    private boolean showCape = true;
    private int textureTick;
    private String saveStatus;
    private long statusUntil;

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
        selection = new StandaloneManagerSelection(
            client.getProviderRegistry()
                .listProviders(),
            client.getAccountManager()
                .listAccounts(),
            connected,
            providerName,
            accountId,
            ProviderDisplayName::displayName);
        focusAccounts = selection.account != null;
    }

    @Override
    public void initGui() {
        menu = null;
        // Same 360 x 240 panel, 120-wide sidebar and four-pixel column padding as the original.
        int panel = Math.max(316, Math.min(360, width - 8));
        left = (width - panel) / 2 + 4;
        right = left + panel - 8;
        top = (height - 240) / 2 + 4;
        detailsX = left + 120;
        providersY = top + 13;
        previewBottom = providersY + PREVIEW_HEIGHT;
        accountsY = previewBottom + 19;
        bottom = accountsY + ACCOUNT_ROWS * ROW;
        reveal();
    }

    // The Show/Hide local row scrolls with the list. Keep it out of the provider selection model.
    private int providerSlots() {
        return selection.providerCount() + (selection.hasLocal() ? 1 : 0);
    }

    private void revealProvider(int index) {
        int slot = selection.hasLocal() && index >= selection.firstLocal() ? index + 1 : index;
        providerOffset = StandaloneManagerSelection.reveal(providerOffset, slot, providerSlots(), PROVIDER_ROWS);
    }

    private void reveal() {
        revealProvider(selection.providers.indexOf(selection.provider));
        accountOffset = StandaloneManagerSelection.reveal(
            accountOffset,
            selection.accounts()
                .indexOf(selection.account),
            selection.accounts()
                .size(),
            ACCOUNT_ROWS);
        copiedUntil = 0;
        if (selection.account != lastTextureQuery) {
            lastTextureQuery = selection.account;
            saveStatus = null;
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
        return StandaloneTextureScreen.allowedActions(selection.provider, selection.account);
    }

    private void rebuild() {
        buttonList.clear();
        textButton(ADD, left, previewBottom - ACTION, SIDE, "wawelauth.gui.add_provider.title", ButtonStyle.NORMAL);
        textButton(DONE, right - 52, bottom - ACTION, 52, "gui.done", ButtonStyle.PRIMARY);
        int max = SIDE - (providerSlots() > PROVIDER_ROWS ? 7 : 0);
        int y = providersY;
        for (int slot = providerOffset; slot < Math.min(providerOffset + PROVIDER_ROWS, providerSlots()); slot++) {
            if (selection.hasLocal() && slot == selection.firstLocal()) {
                int w = max * 7 / 10;
                PopupFrame.Button toggle = new PopupFrame.Button(
                    LOCAL,
                    left + (max - w) / 2,
                    y + 1,
                    w,
                    10,
                    GuiText.tr(MANAGER + (selection.expanded ? "hide_local" : "show_local")),
                    ButtonStyle.NORMAL);
                toggle.textScale = 0.8f;
                buttonList.add(toggle);
                y += 12;
                continue;
            }
            int relative = slot - providerOffset;
            ClientProvider provider = selection.providers.get(providerIndex(relative));
            Entry gear = new Entry(SETTINGS + relative, left, y, ROW, GuiText.tr(MANAGER + "provider_settings"));
            gear.enabled = !BuiltinProviders.isOfflineProvider(provider.getName());
            buttonList.add(gear);
            buttonList.add(
                new Entry(
                    PROVIDER + relative,
                    left + 15,
                    y,
                    max - 15,
                    ProviderDisplayName.displayName(provider.getName())));
            y += ROW;
        }
        int listWidth = SIDE - (selection.accounts()
            .size() > ACCOUNT_ROWS ? 7 : 0);
        for (int i = 0; i < ACCOUNT_ROWS && i + accountOffset < selection.accounts()
            .size(); i++) {
            ClientAccount row = selection.accounts()
                .get(i + accountOffset);
            buttonList.add(
                new Entry(ACCOUNT + i, left, accountsY + i * ROW, listWidth, StandaloneManagerSelection.name(row)));
        }
        buttonList.add(new Icon(MENU, detailsX + 3, previewBottom - 19, ACTION, MANAGER + "menu", MENU_ICON));
        // The optional renderer switch is only present when explicitly trying standalone with ModularUI installed.
        if (AccountNavigator.classicAvailable())
            textButton(CLASSIC, detailsX + 23, previewBottom - 19, 62, MANAGER + "classic", ButtonStyle.NORMAL);
        visibleActions = actions.current(selection.provider);
        textureActions = allowedTextures();
        if (selection.provider == null) return;
        boolean offline = BuiltinProviders.isOfflineProvider(selection.providerName());
        int x = detailsX;
        y = bottom - ACTION;
        int step = Math.min(20, (right - detailsX - 52 - ACTION) / 6);
        if (StandaloneManagerSelection.local(selection.provider)
            && LocalAuthProviderResolver.isLocalAuthProvider(selection.provider)) {
            buttonList.add(new Action(TRUST, x, y, "wawelauth.gui.local_auth.trust_refresh", AccountActionIcon.TRUST));
            buttonList.add(new Action(FINGERPRINT, x + step, y, COMMON + "fingerprint", AccountActionIcon.FINGERPRINT));
            x += 2 * step;
        }
        buttonList.add(new Action(LOGIN, x, y, COMMON + (offline ? "add_account" : "login"), AccountActionIcon.LOGIN));
        x += step;
        if (visibleActions.canRegister()) {
            buttonList.add(new Action(REGISTER, x, y, COMMON + "register", AccountActionIcon.REGISTER));
            x += step;
        }
        if (selection.account == null) return;
        if (!offline) {
            buttonList.add(new Action(REAUTH, x, y, MANAGER + "reauth", AccountActionIcon.REAUTH));
            x += step;
        }
        if (visibleActions.canManageCredentials()) {
            buttonList.add(new Action(CREDENTIALS, x, y, MANAGER + "credentials", AccountActionIcon.CREDENTIALS));
            x += step;
        }
        buttonList.add(new Action(REMOVE, x, y, MANAGER + "remove_account", AccountActionIcon.REMOVE));
        if (selection.account.getProfileUuid() != null) buttonList.add(
            new Entry(
                UUID,
                detailsX,
                accountsY,
                right - detailsX,
                selection.account.getProfileUuid()
                    .toString()));
        buttonList.add(
            new Icon(
                TOGGLE_CAPE,
                right - 25,
                previewBottom - 25,
                22,
                MANAGER + (showCape ? "cape_toggle_on" : "cape_toggle_off"),
                showCape ? CAPE_ON : CAPE_OFF));
        x = detailsX;
        y = accountsY + 19 + (offline ? 0 : 10);
        for (int id = SET_SKIN; id <= REMOVE_CAPE; id++) {
            if ((textureActions & (1 << (id - SET_SKIN))) == 0) continue;
            String key = switch (id) {
                case SET_SKIN -> offline ? "offline_set_skin_title" : "upload_skin_title";
                case SET_CAPE -> offline ? "offline_set_cape_title" : "upload_cape_title";
                case RESET_SKIN -> "reset_skin";
                default -> "remove_cape";
            };
            ResourceLocation image = id == SET_CAPE ? MODEL : id == REMOVE_CAPE ? RESET_CAPE : SKIN_MODEL;
            buttonList.add(new Icon(id, x, y, 24, MANAGER + key, image));
            x += 29;
        }
    }

    private int providerIndex(int relative) {
        int slot = relative + providerOffset;
        return selection.hasLocal() && slot > selection.firstLocal() ? slot - 1 : slot;
    }

    private void textButton(int id, int x, int y, int w, String key, ButtonStyle style) {
        PopupFrame.Button button = new PopupFrame.Button(id, x, y, w, GuiText.tr(key), style);
        button.height = ACTION;
        buttonList.add(button);
    }

    @Override
    public void updateScreen() {
        actions.update(selection.provider, client.getAccountManager()::probeAccountActions);
        boolean changed = ++textureTick % 20 == 0 && refreshExports();
        if (changed || visibleActions != actions.current(selection.provider) || textureActions != allowedTextures())
            rebuild();
    }

    private AccountStatus status(ClientAccount row) {
        AccountStatus live = client.getAccountManager()
            .getAccountStatus(row.getId());
        return live == null ? row.getStatus() : live;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float ticks) {
        PopupFrame.managerBackground(this);
        if (mc.theWorld == null) {
            drawGradientRect(0, 0, width, height, 0x80FFFFFF, 0x00FFFFFF);
            drawGradientRect(0, 0, width, height, 0x00000000, 0x80000000);
        }
        drawGradientRect(0, 0, width, height, STRIP_TOP, STRIP_BOTTOM);
        int mx = mouseX, my = mouseY;
        if (menu != null) mouseX = mouseY = -10000;
        tooltip = null;
        sidebar(providersY, PROVIDER_ROWS, providerOffset, providerSlots(), "providers");
        sidebar(
            accountsY,
            ACCOUNT_ROWS,
            accountOffset,
            selection.accounts()
                .size(),
            "accounts");
        drawRect(detailsX, providersY, right, previewBottom, 0x50000000);
        ClientAccount row = selection.account;
        int span = right - detailsX;
        if (row != null) {
            StandaloneManagerPreview.draw(
                client.getTextureResolver(),
                selection.provider,
                row,
                showCape,
                detailsX,
                providersY,
                span,
                PREVIEW_HEIGHT,
                mouseX,
                mouseY);
        }
        PopupFrame.texture(LOGO, right - 26, providersY + 2, 24, 24, 0xFFFFFFFF);
        label(
            row == null ? GuiText.tr(COMMON + "no_account_selected") : StandaloneManagerSelection.name(row),
            detailsX,
            previewBottom + 8,
            span,
            PopupFrame.TEXT_PRIMARY);
        if (row != null) {
            if (row.getProfileUuid() == null) PopupFrame.text(
                GuiText.tr(MANAGER + "no_profile_bound"),
                detailsX,
                accountsY + 1,
                .8f,
                PopupFrame.TEXT_SECONDARY);
            if (!BuiltinProviders.isOfflineProvider(selection.providerName())) {
                AccountStatus status = status(row);
                PopupFrame.text(
                    GuiText.tr(MANAGER + "status_line", StatusColors.getLabel(status)),
                    detailsX,
                    accountsY + 11,
                    .8f,
                    StatusColors.getColor(status));
            }
            if (saveStatus != null && Minecraft.getSystemTime() < statusUntil) {
                label(saveStatus, detailsX, bottom - 30, span, PopupFrame.THEME_LIGHTER);
                if (mouseX >= detailsX && mouseX < right && mouseY >= bottom - 30 && mouseY < bottom - 20)
                    tooltip = saveStatus;
            }
        }
        super.drawScreen(mouseX, mouseY, ticks);
        if (menu != null) {
            menu.draw(mx, my);
            return;
        }
        for (Object value : buttonList) {
            GuiButton button = (GuiButton) value;
            if (button instanceof PopupFrame.Button && button.func_146115_a()
                && fontRendererObj.getStringWidth(button.displayString) > button.width - 8)
                tooltip = button.displayString;
        }
        if (tooltip != null) {
            List<String> lines = fontRendererObj.listFormattedStringToWidth(tooltip, Math.min(232, width - 32));
            int longest = 0;
            for (String line : lines) longest = Math.max(longest, fontRendererObj.getStringWidth(line));
            int anchor = mouseX + longest + 18 > width ? Math.max(mouseX, longest + 23) : mouseX;
            drawHoveringText(lines, anchor, mouseY, fontRendererObj);
        }
    }

    private void sidebar(int y, int rows, int offset, int count, String title) {
        label(GuiText.tr(MANAGER + title), left, y - 11, SIDE, PopupFrame.THEME_LIGHTER);
        drawGradientRect(left, y, left + SIDE, y + rows * ROW, STRIP_TOP, STRIP_BOTTOM);
        PopupFrame.scrollbar(left + SIDE - 7, y, rows * ROW, offset, rows, count);
    }

    private void label(String text, int x, int y, int w, int color) {
        fontRendererObj.drawString(GuiText.ellipsizeToPixelWidth(text, w), x, y, color);
    }

    private String copyHint(int id, String value) {
        boolean copied = copiedId == id && copiedUntil > Minecraft.getSystemTime();
        return value + "\n" + EnumChatFormatting.GRAY + GuiText.tr(COMMON + (copied ? "copied" : "click_to_copy"));
    }

    private void badge(int x, int y, int color) {
        // Same check mark as the built-in badge in the ModularUI provider list.
        drawRect(x + 3, y + 4, x + 4, y + 6, color);
        drawRect(x + 4, y + 5, x + 5, y + 7, color);
        drawRect(x + 5, y + 4, x + 6, y + 6, color);
        drawRect(x + 6, y + 3, x + 7, y + 5, color);
    }

    private final class Entry extends GuiButton {

        Entry(int id, int x, int y, int width, String title) {
            super(id, x, y, width, id == UUID ? 10 : ROW, title);
        }

        @Override
        public void drawButton(Minecraft game, int mx, int my) {
            boolean over = field_146123_n = mousePressed(game, mx, my);
            int x = xPosition, y = yPosition;
            if (id == UUID) {
                String uuid = displayString;
                if (fontRendererObj.getStringWidth(uuid) * .8f > width)
                    uuid = uuid.substring(0, 8) + "..." + uuid.substring(24);
                PopupFrame.text(uuid, x, y + 1, .8f, over ? PopupFrame.THEME_LIGHTER : PopupFrame.TEXT_SECONDARY);
                if (over) tooltip = copyHint(id, displayString);
                return;
            }
            if (id >= SETTINGS && id < ACCOUNT) {
                if (over) drawRect(x, y, x + width, y + height, PopupFrame.BUTTON_HOVER);
                PopupFrame.texture(GEAR, x + 2, y + 2, 10, 10, !enabled ? 0xFF777777 : over ? 0xFFFFFFFF : 0xFFE0E0E0);
                if (over) tooltip = displayString;
                return;
            }
            if (id >= ACCOUNT) {
                ClientAccount row = selection.accounts()
                    .get(accountOffset + id - ACCOUNT);
                boolean active = row == selection.account;
                PopupFrame.row(x, y, width, height, active, over);
                AccountFace.draw(displayString, row.getProfileUuid(), selection.provider, x + 2, y + 3, 8, 8, 1f);
                drawRect(x + 13, y + 3, x + 21, y + 11, 0xB0000000);
                drawRect(x + 14, y + 4, x + 20, y + 10, StatusColors.getColor(status(row)));
                label(
                    displayString,
                    x + 24,
                    y + 3,
                    width - 27,
                    active || over ? PopupFrame.THEME_LIGHTER : PopupFrame.TEXT_SECONDARY);
                if (over) tooltip = displayString + "\n" + StatusColors.getLabel(status(row));
                return;
            }
            ClientProvider source = selection.providers.get(providerIndex(id - PROVIDER));
            boolean active = selection.provider == source;
            PopupFrame.row(x, y, width, height, active, over);
            boolean builtin = BuiltinProviders.isBuiltinProvider(source.getName());
            String name = GuiText.ellipsizeToPixelWidth(displayString, Math.min(84, width - (builtin ? 15 : 5)));
            int start = x + (width - fontRendererObj.getStringWidth(name) - (builtin ? 13 : 0)) / 2;
            int color = active || over ? PopupFrame.THEME_LIGHTER : PopupFrame.TEXT_SECONDARY;
            fontRendererObj.drawString(name, start, y + 3, color);
            if (builtin) badge(start + fontRendererObj.getStringWidth(name) + 2, y + 2, color);
            if (over) tooltip = displayString;
        }
    }

    private final class Icon extends GuiButton {

        private final ResourceLocation image;

        Icon(int id, int x, int y, int size, String key, ResourceLocation image) {
            super(id, x, y, size, size, GuiText.tr(key));
            this.image = image;
        }

        @Override
        public void drawButton(Minecraft game, int x, int y) {
            boolean over = field_146123_n = mousePressed(game, x, y);
            drawRect(
                xPosition,
                yPosition,
                xPosition + width,
                yPosition + height,
                over ? PopupFrame.BUTTON_HOVER : PopupFrame.BUTTON_IDLE);
            if (id >= SET_SKIN) {
                PopupFrame.texture(image, xPosition + 8, yPosition + 4, 8, 16, over ? 0xFFFFFFFF : 0xFFB8B8B8);
                if (id >= RESET_SKIN)
                    PopupFrame.texture(image, xPosition + 8, yPosition + 4, 8, 16, over ? 0xAAFF5555 : 0x99D84444);
            } else PopupFrame
                .texture(image, xPosition + 2, yPosition + 2, width - 4, height - 4, over ? 0xFFFFFFFF : 0xFFE0E0E0);
            if (over) tooltip = displayString;
        }
    }

    private final class Action extends GuiButton {

        private final AccountActionIcon sprite;

        Action(int id, int x, int y, String key, AccountActionIcon sprite) {
            super(id, x, y, ACTION, ACTION, GuiText.tr(key));
            this.sprite = sprite;
        }

        @Override
        public void drawButton(Minecraft game, int x, int y) {
            boolean over = field_146123_n = mousePressed(game, x, y);
            ButtonStyle style = id == REMOVE ? ButtonStyle.DANGER : ButtonStyle.NORMAL;
            drawRect(
                xPosition,
                yPosition,
                xPosition + width,
                yPosition + height,
                over ? style.hoverBackground : style.background);
            sprite.draw(
                game,
                xPosition + 2,
                yPosition + 2,
                id == REMOVE ? (over ? 0xFFFF5555 : 0xFFD84444) : over ? style.hoverLabel : style.label);
            if (over) tooltip = id == FINGERPRINT
                ? displayString + "\n" + copyHint(id, selection.provider.getPublicKeyFingerprint())
                : displayString;
        }
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (menu != null) menu.mouseClicked(x, y, button);
        else super.mouseClicked(x, y, button);
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int move = -Integer.signum(Mouse.getEventDWheel());
        if (menu != null || move == 0 || mc.currentScreen != this) return;
        int x = Mouse.getEventX() * width / mc.displayWidth;
        int y = height - Mouse.getEventY() * height / mc.displayHeight - 1;
        if (x < left || x >= left + SIDE) return;
        if (y >= providersY && y < providersY + PROVIDER_ROWS * ROW) {
            providerOffset = StandaloneManagerSelection
                .reveal(providerOffset + move, -1, providerSlots(), PROVIDER_ROWS);
        } else if (y >= accountsY && y < bottom) {
            accountOffset = StandaloneManagerSelection.reveal(
                accountOffset + move,
                -1,
                selection.accounts()
                    .size(),
                ACCOUNT_ROWS);
        } else return;
        rebuild();
    }

    @Override
    protected void keyTyped(char typed, int key) {
        if (menu != null) {
            menu.keyTyped(key);
            return;
        }
        if (key == Keyboard.KEY_ESCAPE) {
            mc.displayGuiScreen(parent);
            return;
        }
        if (key == Keyboard.KEY_TAB || key == Keyboard.KEY_LEFT || key == Keyboard.KEY_RIGHT) {
            focusAccounts = !selection.accounts()
                .isEmpty() && (key == Keyboard.KEY_TAB ? !focusAccounts : key == Keyboard.KEY_RIGHT);
            reveal();
            return;
        }
        if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
            if (selection.provider != null)
                login(null, focusAccounts && !BuiltinProviders.isOfflineProvider(selection.providerName()));
            return;
        }
        if (key == Keyboard.KEY_DELETE && focusAccounts && selection.account != null) {
            mc.displayGuiScreen(new RemoveConfirmation());
            return;
        }
        int count = focusAccounts ? selection.accounts()
            .size() : selection.providerCount();
        if (count == 0) return;
        int index = focusAccounts ? selection.accounts()
            .indexOf(selection.account) : selection.providers.indexOf(selection.provider);
        int page = focusAccounts ? ACCOUNT_ROWS : PROVIDER_ROWS;
        switch (key) {
            case Keyboard.KEY_UP:
                index--;
                break;
            case Keyboard.KEY_DOWN:
                index++;
                break;
            case Keyboard.KEY_PRIOR:
                index -= page;
                break;
            case Keyboard.KEY_NEXT:
                index += page;
                break;
            case Keyboard.KEY_HOME:
                index = 0;
                break;
            case Keyboard.KEY_END:
                index = count - 1;
                break;
            default:
                return;
        }
        index = Math.max(0, Math.min(index, count - 1));
        if (focusAccounts) selection.account = selection.accounts()
            .get(index);
        else selection.select(selection.providers.get(index));
        reveal();
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        int id = button.id;
        if (id >= ACCOUNT) {
            selection.account = selection.accounts()
                .get(accountOffset + id - ACCOUNT);
            focusAccounts = true;
            reveal();
        } else if (id >= SETTINGS || id == ADD) {
            ClientProvider subject = id == ADD ? null : selection.providers.get(providerIndex(id - SETTINGS));
            AccountNavigator.openProviderForm(parent, subject, selection.providerName(), selection.accountId());
        } else if (id >= PROVIDER) {
            focusAccounts = false;
            selection.select(selection.providers.get(providerIndex(id - PROVIDER)));
            reveal();
        } else if (id == LOCAL) {
            selection.expanded = !selection.expanded;
            focusAccounts = false;
            if (selection.expanded) {
                revealProvider(selection.firstLocal());
                rebuild();
            } else {
                if (selection.providers.indexOf(selection.provider) >= selection.providerCount()) {
                    selection.select(selection.providers.get(0));
                }
                reveal();
            }
        } else if (id == DONE) mc.displayGuiScreen(parent);
        else if (id == CLASSIC)
            AccountNavigator.openClassicManager(parent, selection.providerName(), selection.accountId());
        else if (id == TRUST) {
            actions.invalidate();
            refresh(selection.providerName(), selection.accountId());
            reveal();
        } else if (id == UUID || id == FINGERPRINT) {
            setClipboardString(
                id == UUID ? selection.account.getProfileUuid()
                    .toString() : selection.provider.getPublicKeyFingerprint());
            copiedId = id;
            copiedUntil = Minecraft.getSystemTime() + 1600;
        } else if (id == LOGIN || id == REAUTH) login(null, id == REAUTH);
        else if (id == REGISTER) register();
        else if (id == CREDENTIALS)
            StandaloneCredentials.open(selection.account, visibleActions, () -> reopen(selection.accountId()));
        else if (id == MENU) {
            menu = new StandaloneManagerMenu(
                width,
                height,
                button,
                () -> menu = null,
                () -> FileUtil.openFolder(Config.getConfigDir()),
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
            TextureFileDialogs.show(this, () -> TextureFileDialogs.pickTexture(title, directory, skin), file -> {
                if (subject != selection.account) return;
                textureDirectory = file.getParentFile();
                editor.selected(skin ? TextureType.SKIN : TextureType.CAPE, file);
            }, this::textureStatus);
        } else if (id == TOGGLE_CAPE) {
            showCape = !showCape;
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
            this::textureStatus);
    }

    private void textureStatus(String message) {
        saveStatus = message;
        statusUntil = Minecraft.getSystemTime() + 6000;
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
                selection.providerName(),
                actions.current(selection.provider),
                client.getAccountManager()::register,
                current,
                username -> {
                    if (username != null && current.getAsBoolean()) login(username, false);
                    else reopen(selection.accountId());
                }));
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
            reauth ? VanillaLoginScreen.prefilled(name, selection.account.getProfileName(), logins, current, result)
                : new VanillaLoginScreen(name, registered, logins, current, result));
    }

    private final class RemoveConfirmation extends VanillaFormScreen {

        private final boolean invalidatesSession = !BuiltinProviders.isOfflineProvider(selection.providerName())
            && selection.account.ownsSession();
        private boolean busy;
        private boolean failed;
        private String note;

        RemoveConfirmation() {
            super(StandaloneAccountManagerScreen.this.selection.providerName());
        }

        @Override
        public void initGui() {
            arrange();
        }

        @Override
        void arrange() {
            note = failed ? GuiText.tr(COMMON + "failed_message", GuiText.tr(MANAGER + "remove_account"))
                : invalidatesSession ? GuiText.tr(MANAGER + "remove_warning") : null;
            form(
                GuiText.tr(MANAGER + "remove_title", StandaloneManagerSelection.name(selection.account)),
                240,
                note == null ? 0 : failed ? textHeight(note) : smallHeight(note, 240),
                1,
                false);
            action(0, 0, 2, 0, "gui.cancel", ButtonStyle.NORMAL).enabled = !busy;
            action(1, 1, 2, 0, COMMON + (busy ? "working" : "remove"), ButtonStyle.DANGER).enabled = !busy;
        }

        @Override
        public void drawScreen(int mouseX, int mouseY, float ticks) {
            background();
            if (failed) paragraph(note, bodyY, PopupFrame.DANGER);
            else if (note != null) smallText(note, bodyY + 1);
            super.drawScreen(mouseX, mouseY, ticks);
        }

        @Override
        protected void keyTyped(char typed, int key) {
            if (key == Keyboard.KEY_ESCAPE && !busy) mc.displayGuiScreen(StandaloneAccountManagerScreen.this);
        }

        @Override
        protected void actionPerformed(GuiButton button) {
            if (busy) return;
            if (button.id == 0) {
                mc.displayGuiScreen(StandaloneAccountManagerScreen.this);
                return;
            }
            long id = selection.accountId();
            if (!currentProvider().getAsBoolean()
                || new AccountLogins(client.getAccountManager()).resolve(selection.providerName(), id) == null) {
                reopen(-1);
                return;
            }
            busy = true;
            failed = false;
            initGui();
            client.getAccountManager()
                .removeAccount(id)
                .whenComplete((ignored, error) -> mc.func_152344_a(() -> {
                    if (error == null) ServerBindingPersistence.clearMissingAccountBindings(client.getAccountManager());
                    if (mc.currentScreen != this) return;
                    if (error == null) reopen(-1);
                    else {
                        busy = false;
                        failed = true;
                        initGui();
                    }
                }));
        }
    }
}
