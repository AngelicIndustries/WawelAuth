package industries.angelic.wawelauth.client.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import industries.angelic.wawelauth.wawelclient.AccountStore;
import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.LocalAuthProviderResolver;
import industries.angelic.wawelauth.wawelclient.LocalProviderReferences;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.platform.ClientPlatform;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;

/** Account manager geometry, navigation and controls shared by the game screens. */
public final class ManagerPanel {

    public static final String MANAGER = "wawelauth.gui.account_manager.";
    public static final String COMMON = "wawelauth.gui.common.";
    public static final int DONE = 0, ADD = 1, LOGIN = 2, REGISTER = 3, REMOVE = 5, REAUTH = 6, LOCAL = 7, UUID = 8,
        CREDENTIALS = 9, MENU = 10, TRUST = 11, FINGERPRINT = 12, TOGGLE_CAPE = 15, SET_SKIN = 16, SET_CAPE = 17,
        RESET_SKIN = 18, REMOVE_CAPE = 19, PROVIDER = 100, SETTINGS = 200, ACCOUNT = 300;
    public static final int ROW = 14, SIDE = 112, PREVIEW_HEIGHT = 101, ACTION = 16;
    public static final int PROVIDER_ROWS = 6, ACCOUNT_ROWS = 7;
    public static final int STRIP_TOP = 0x30000000, STRIP_BOTTOM = 0x78000000;

    public enum Move {
        TAB,
        LEFT,
        RIGHT,
        UP,
        DOWN,
        PREVIOUS,
        NEXT,
        FIRST,
        LAST
    }

    public static final class Control {

        public final int id, x, y, width, height;
        public final String title, image;
        public final boolean enabled;
        public final AccountActionIcon icon;

        Control(int id, int x, int y, int width, int height, String title, boolean enabled, AccountActionIcon icon) {
            this(id, x, y, width, height, title, enabled, icon, null);
        }

        Control(int id, int x, int y, int size, String key, String image) {
            this(id, x, y, size, size, ClientPlatform.tr(key), true, null, image);
        }

        private Control(int id, int x, int y, int width, int height, String title, boolean enabled,
            AccountActionIcon icon, String image) {
            this.image = image;
            this.id = id;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.title = title;
            this.enabled = enabled;
            this.icon = icon;
        }

        Control(int id, int x, int y, String key, AccountActionIcon icon) {
            this(id, x, y, ACTION, ACTION, ClientPlatform.tr(key), true, icon);
        }
    }

    final StandaloneManagerSelection selection;
    public int left, right, top, bottom, detailsX, providersY, accountsY, previewBottom;
    public int providerOffset, accountOffset;
    public boolean focusAccounts;
    public final Scrollbar providersBar = new Scrollbar();
    public final Scrollbar accountsBar = new Scrollbar();

    public static ManagerPanel load(AccountStore store, String connectedFingerprint, String provider, long accountId) {
        List<ClientProvider> providers = store.registry.listProviders();
        String connected = LocalProviderReferences.connectedProvider(providers, connectedFingerprint);
        return new ManagerPanel(providers, store.manager.listAccounts(), connected, provider, accountId);
    }

    ManagerPanel(List<ClientProvider> providers, List<ClientAccount> accounts, String connected, String requested,
        long id) {
        selection = new StandaloneManagerSelection(
            providers,
            accounts,
            connected,
            requested,
            id,
            ProviderDisplayName::displayName);
        focusAccounts = selection.account != null;
        reveal();
    }

    public void resize(int width, int height) {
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

    public ClientAccount account() {
        return selection.account;
    }

    public ClientProvider provider() {
        return selection.provider;
    }

    public String providerName() {
        return selection.providerName();
    }

    public long accountId() {
        return selection.accountId();
    }

    public boolean offline() {
        return BuiltinProviders.isOfflineProvider(providerName());
    }

    public int accountCount() {
        return selection.accounts()
            .size();
    }

    public int providerSlots() {
        return selection.providerCount() + (selection.hasLocal() ? 1 : 0);
    }

    public ClientAccount accountAt(int id) {
        return selection.accounts()
            .get(accountOffset + id - ACCOUNT);
    }

    public ClientProvider providerAt(int id) {
        int slot = providerOffset + id - (id >= SETTINGS ? SETTINGS : PROVIDER);
        return selection.providers.get(selection.hasLocal() && slot > selection.firstLocal() ? slot - 1 : slot);
    }

    public String name() {
        return StandaloneManagerSelection.name(account());
    }

    public boolean current(ClientProvider live) {
        return provider() != null && StandaloneManagerSelection.sameProvider(provider(), live);
    }

    public int logoX() {
        return right - 26;
    }

    public int logoY() {
        return providersY + 2;
    }

    public boolean overLogo(int x, int y) {
        return x >= logoX() && x < logoX() + 24 && y >= logoY() && y < logoY() + 24;
    }

    public void drawSpinner(GuiFill draw) {
        int inset = (ACTION - LoadingSpinner.SIZE) / 2;
        LoadingSpinner.draw(draw, detailsX + ACTION + 6 + inset, previewBottom - ACTION - 3 + inset);
    }

    public boolean scrollbar(Scrollbar.Event event, int x, int y, Runnable rebuild) {
        return providersBar.handle(event, x, y, providerOffset, next -> {
            providerOffset = next;
            rebuild.run();
        }) || accountsBar.handle(event, x, y, accountOffset, next -> {
            accountOffset = next;
            rebuild.run();
        });
    }

    private void revealProvider(int index) {
        providersBar
            .layout(left + SIDE - Scrollbar.WIDTH, providersY, PROVIDER_ROWS * ROW, PROVIDER_ROWS, providerSlots());
        int slot = selection.hasLocal() && index >= selection.firstLocal() ? index + 1 : index;
        providerOffset = StandaloneManagerSelection.reveal(providerOffset, slot, providerSlots(), PROVIDER_ROWS);
    }

    /** A confirmation can outlive the selected row in the shared store. */
    public boolean currentAccount(ClientAccount live) {
        return sameAccount(account(), live);
    }

    public static boolean sameAccount(ClientAccount selected, ClientAccount live) {
        return live != null && selected != null
            && live.getId() == selected.getId()
            && live.getCreatedAt() == selected.getCreatedAt()
            && Objects.equals(selected.getProviderName(), live.getProviderName())
            && Objects.equals(selected.getUserUuid(), live.getUserUuid())
            && Objects.equals(selected.getProfileUuid(), live.getProfileUuid());
    }

    public void reveal() {
        revealProvider(selection.providers.indexOf(provider()));
        accountsBar.layout(left + SIDE - Scrollbar.WIDTH, accountsY, ACCOUNT_ROWS * ROW, ACCOUNT_ROWS, accountCount());
        accountOffset = StandaloneManagerSelection.reveal(
            accountOffset,
            selection.accounts()
                .indexOf(account()),
            accountCount(),
            ACCOUNT_ROWS);
    }

    public boolean scroll(int x, int y, int move) {
        if (move == 0 || x < left || x >= left + SIDE) return false;
        if (y >= providersY && y < providersY + PROVIDER_ROWS * ROW) providerOffset = StandaloneManagerSelection
            .reveal(providerOffset + move, -1, providerSlots(), PROVIDER_ROWS);
        else if (y >= accountsY && y < bottom)
            accountOffset = StandaloneManagerSelection.reveal(accountOffset + move, -1, accountCount(), ACCOUNT_ROWS);
        else return false;
        return true;
    }

    public void move(Move key) {
        if (key == Move.TAB || key == Move.LEFT || key == Move.RIGHT) {
            focusAccounts = accountCount() > 0 && (key == Move.TAB ? !focusAccounts : key == Move.RIGHT);
        } else {
            int count = focusAccounts ? accountCount() : selection.providerCount();
            if (count == 0) return;
            int current = focusAccounts ? selection.accounts()
                .indexOf(account()) : selection.providers.indexOf(provider());
            int page = focusAccounts ? ACCOUNT_ROWS : PROVIDER_ROWS;
            int index = switch (key) {
                case UP -> current - 1;
                case DOWN -> current + 1;
                case PREVIOUS -> current - page;
                case NEXT -> current + page;
                case FIRST -> 0;
                case LAST -> count - 1;
                default -> current;
            };
            index = Math.max(0, Math.min(index, count - 1));
            if (focusAccounts) selection.account = selection.accounts()
                .get(index);
            else selection.select(selection.providers.get(index));
        }
        reveal();
    }

    /** Handle sidebar controls only. No selection here changes the current game session. */
    public boolean select(int id) {
        if (id >= ACCOUNT) {
            selection.account = accountAt(id);
            focusAccounts = true;
        } else if (id >= PROVIDER && id < SETTINGS) {
            focusAccounts = false;
            selection.select(providerAt(id));
        } else if (id == LOCAL) {
            selection.expanded = !selection.expanded;
            focusAccounts = false;
            if (selection.expanded) {
                revealProvider(selection.firstLocal());
                return true;
            }
            if (selection.providers.indexOf(provider()) >= selection.providerCount())
                selection.select(selection.providers.get(0));
        } else return false;
        reveal();
        return true;
    }

    public int menuX() {
        return detailsX + 3;
    }

    public int menuY() {
        return previewBottom - ACTION - 3;
    }

    public List<Control> controls(AccountActions actions, boolean loginAvailable, PreviewBackMode mode, int textures) {
        List<Control> out = new ArrayList<>();
        out.add(
            new Control(
                ADD,
                left,
                previewBottom - ACTION,
                SIDE,
                ACTION,
                ClientPlatform.tr("wawelauth.gui.add_provider.title"),
                true,
                null));
        out.add(new Control(DONE, right - 52, bottom - ACTION, 52, ACTION, ClientPlatform.tr("gui.done"), true, null));
        out.add(new Control(MENU, menuX(), menuY(), ACTION, MANAGER + "menu", "textures/gui/menu.png"));
        if (account() != null) {
            out.add(
                new Control(
                    TOGGLE_CAPE,
                    right - PreviewButton.SIZE - 3,
                    previewBottom - PreviewButton.SIZE - 3,
                    PreviewButton.SIZE,
                    mode.translationKey(),
                    mode.icon()));
            for (TextureEditor.Action action : TextureEditor.actions(this, textures))
                out.add(new Control(action.id, action.x, action.y, 24, action.key, action.image));
        }
        int max = SIDE - (providerSlots() > PROVIDER_ROWS ? Scrollbar.WIDTH : 0);
        int y = providersY;
        for (int slot = providerOffset; slot < Math.min(providerOffset + PROVIDER_ROWS, providerSlots()); slot++) {
            if (selection.hasLocal() && slot == selection.firstLocal()) {
                int w = max * 7 / 10;
                out.add(
                    new Control(
                        LOCAL,
                        left + (max - w) / 2,
                        y + 1,
                        w,
                        10,
                        ClientPlatform.tr(MANAGER + (selection.expanded ? "hide_local" : "show_local")),
                        true,
                        null));
                y += 12;
                continue;
            }
            int relative = slot - providerOffset;
            ClientProvider p = providerAt(PROVIDER + relative);
            out.add(
                new Control(
                    SETTINGS + relative,
                    left,
                    y,
                    ROW,
                    ROW,
                    ClientPlatform.tr(MANAGER + "provider_settings"),
                    !BuiltinProviders.isOfflineProvider(p.getName()),
                    null));
            out.add(
                new Control(
                    PROVIDER + relative,
                    left + 15,
                    y,
                    max - 15,
                    ROW,
                    ProviderDisplayName.displayName(p.getName()),
                    true,
                    null));
            y += ROW;
        }
        int w = SIDE - (accountCount() > ACCOUNT_ROWS ? Scrollbar.WIDTH : 0);
        for (int i = 0; i < ACCOUNT_ROWS && i + accountOffset < accountCount(); i++) {
            out.add(
                new Control(
                    ACCOUNT + i,
                    left,
                    accountsY + i * ROW,
                    w,
                    ROW,
                    StandaloneManagerSelection.name(accountAt(ACCOUNT + i)),
                    true,
                    null));
        }
        if (provider() == null) return out;
        int x = detailsX;
        y = bottom - ACTION;
        int step = Math.min(20, (right - detailsX - 52 - ACTION) / 6);
        if (provider().isManagedLocal() && LocalAuthProviderResolver.isLocalAuthProvider(provider())) {
            out.add(new Control(TRUST, x, y, "wawelauth.gui.local_auth.trust_refresh", AccountActionIcon.TRUST));
            x += step;
            out.add(new Control(FINGERPRINT, x, y, COMMON + "fingerprint", AccountActionIcon.FINGERPRINT));
            x += step;
        }
        if (loginAvailable) {
            out.add(new Control(LOGIN, x, y, COMMON + (offline() ? "add_account" : "login"), AccountActionIcon.LOGIN));
            x += step;
        }
        if (actions.canRegister()) {
            out.add(new Control(REGISTER, x, y, COMMON + "register", AccountActionIcon.REGISTER));
            x += step;
        }
        if (account() == null) return out;
        if (loginAvailable && !offline()) {
            out.add(new Control(REAUTH, x, y, MANAGER + "reauth", AccountActionIcon.REAUTH));
            x += step;
        }
        if (actions.canManageCredentials()) {
            out.add(new Control(CREDENTIALS, x, y, MANAGER + "credentials", AccountActionIcon.CREDENTIALS));
            x += step;
        }
        out.add(new Control(REMOVE, x, y, MANAGER + "remove_account", AccountActionIcon.REMOVE));
        if (account().getProfileUuid() != null) out.add(
            new Control(
                UUID,
                detailsX,
                accountsY,
                right - detailsX,
                10,
                account().getProfileUuid()
                    .toString(),
                true,
                null));
        return out;
    }
}
