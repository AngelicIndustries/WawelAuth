package industries.angelic.wawelauth.client.gui;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

import industries.angelic.wawelauth.wawelclient.AccountActionPolicy;
import industries.angelic.wawelauth.wawelclient.AccountManager;
import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.TextureUploadSupport;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.platform.ClientPlatform;
import industries.angelic.wawelauth.wawelcore.data.TextureType;

/** One draft, bound to the provider and account that opened it. Only submit writes to the store. */
public final class TextureEditor {

    static final String KEY = "wawelauth.gui.account_manager.";
    public static final int BACK = 0, SKIN = 1, CAPE = 2, CONFIRM = 5, CLASSIC = 6, SLIM = 7;
    public static final int PREVIEW_MODE = 8;
    public static final int GAP = PopupPalette.FORM_GAP;
    public static final int PAD = PopupPalette.FORM_PADDING;
    public static final int HEADER = 14 + GAP;
    public static final int LINE = 10;
    public static final int MODEL_SIZE = 24;
    public static final int PANEL_HEIGHT = 92;

    public enum Style {
        NORMAL,
        PRIMARY,
        DANGER,
        ZONE,
        ICON
    }

    public static final class Control {

        public final int id;
        public final int x;
        public final int y;
        public final int width;
        public final int height;
        public final String key;
        public final Style style;
        public final boolean enabled;

        Control(int id, int x, int y, int width, int height, String key, Style style, boolean enabled) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.key = key;
            this.style = style;
            this.enabled = enabled;
        }
    }

    public static final class Action {

        public final int id;
        public final int x;
        public final int y;
        public final String key;
        public final String image;

        Action(int id, int x, int y, String key, String image) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.key = key;
            this.image = image;
        }
    }

    private final AccountManager manager;
    private final ClientProvider provider;
    private final ClientAccount account;
    private final BooleanSupplier current;
    private final boolean offline;
    public TextureType type;
    private File file;
    public File dropped;
    public boolean reset, slim;
    private CompletableFuture<String> pending;
    public String status = "";
    public int statusColor = PopupPalette.TEXT_SECONDARY;
    public int left, top, inner, previewY, previewHeight, controls, bottom;
    private int width, height;
    public final List<Control> buttons = new ArrayList<>();

    public TextureEditor(AccountManager manager, ClientProvider provider, ClientAccount account,
        BooleanSupplier current) {
        this.manager = manager;
        this.provider = provider;
        this.account = account;
        this.current = current;
        offline = BuiltinProviders.isOfflineProvider(provider.getName());
    }

    private static TextureUploadSupport rights(AccountManager manager, ClientProvider provider, ClientAccount account) {
        if (provider == null || account == null
            || account.getProfileUuid() == null
            || !provider.getName()
                .equals(account.getProviderName()))
            return TextureUploadSupport.NONE;
        return manager.peekUploadSupport(account.getId(), provider.getName());
    }

    /** Bits follow the manager's button order (set skin, set cape, reset skin, remove cape). */
    public static int allowedActions(AccountManager manager, ClientProvider provider, ClientAccount account) {
        if (provider == null || account == null) return 0;
        TextureUploadSupport rights = rights(manager, provider, account);
        TextureUploadSupport uploads = AccountActionPolicy.uploads(provider, rights);
        TextureUploadSupport resets = AccountActionPolicy.resets(provider, rights);
        return (uploads.skin() ? 1 : 0) | (uploads.cape() ? 2 : 0) | (resets.skin() ? 4 : 0) | (resets.cape() ? 8 : 0);
    }

    public boolean permitted(boolean upload, TextureType target) {
        TextureUploadSupport rights = rights(manager, provider, account);
        TextureUploadSupport access = upload ? AccountActionPolicy.uploads(provider, rights)
            : AccountActionPolicy.resets(provider, rights);
        return target == TextureType.SKIN ? access.skin() : access.cape();
    }

    public static List<Action> actions(ManagerPanel panel, int mask) {
        List<Action> actions = new ArrayList<>();
        boolean offline = panel.offline();
        int x = panel.detailsX;
        int y = panel.accountsY + 19 + (offline ? 0 : 10);
        for (int id = ManagerPanel.SET_SKIN; id <= ManagerPanel.REMOVE_CAPE; id++) {
            if ((mask & (1 << (id - ManagerPanel.SET_SKIN))) == 0) continue;
            String key = switch (id) {
                case ManagerPanel.SET_SKIN -> offline ? "offline_set_skin_title" : "upload_skin_title";
                case ManagerPanel.SET_CAPE -> offline ? "offline_set_cape_title" : "upload_cape_title";
                case ManagerPanel.RESET_SKIN -> "reset_skin";
                default -> "remove_cape";
            };
            String suffix = id == ManagerPanel.SET_CAPE ? "_cape" : id == ManagerPanel.REMOVE_CAPE ? "_cape_grey" : "";
            actions.add(new Action(id, x, y, KEY + key, "textures/player_model_wide" + suffix + ".png"));
            x += 29;
        }
        return actions;
    }

    public void layout(int width, int height) {
        this.width = width;
        this.height = height;
        buttons.clear();
        if (dropped != null) {
            frame(220, 70);
            zone(
                SKIN,
                left + 6,
                "wawelauth.gui.drop.zone_skin",
                dropped.getName()
                    .toLowerCase(java.util.Locale.ROOT)
                    .endsWith(".png") && permitted(true, TextureType.SKIN));
            zone(CAPE, left + 114, "wawelauth.gui.drop.zone_cape", permitted(true, TextureType.CAPE));
            return;
        }
        if (type == null) {
            // The selected image could not be decoded. Keep the error visible without offering a reset.
            frame(240, HEADER + LINE + GAP + PopupPalette.CONTROL_HEIGHT);
            previewY = top + HEADER;
            button(BACK, left, bottom - PopupPalette.CONTROL_HEIGHT, inner, "gui.cancel", Style.NORMAL, true);
            return;
        }

        boolean upload = !reset;
        boolean skin = type == TextureType.SKIN;
        int modelRow = upload && skin ? MODEL_SIZE + GAP : 0;
        int fixed = HEADER + LINE + GAP + modelRow + PopupPalette.CONTROL_HEIGHT;
        previewHeight = upload ? Math.min(PANEL_HEIGHT, height - 2 * (PAD + GAP) - fixed - GAP) : 0;
        frame(upload ? 240 : 210, fixed + (upload ? previewHeight + GAP : 0));
        previewY = top + HEADER;
        controls = bottom - PopupPalette.CONTROL_HEIGHT;
        if (upload) icon(
            PREVIEW_MODE,
            left + inner - PreviewButton.SIZE - 3,
            previewY + previewHeight - PreviewButton.SIZE - 4,
            PreviewButton.SIZE);
        if (upload && skin) {
            icon(SLIM, left + 64, controls - modelRow, MODEL_SIZE);
            icon(CLASSIC, left + 93, controls - modelRow, MODEL_SIZE);
        }
        int half = (inner - GAP) / 2;
        button(BACK, left, controls, half, "gui.cancel", Style.NORMAL, true);
        String action = upload ? KEY + (offline ? "apply" : "upload")
            : skin ? "wawelauth.gui.common.reset" : KEY + "remove_cape_short";
        button(
            CONFIRM,
            left + half + GAP,
            controls,
            half,
            action,
            upload ? Style.PRIMARY : Style.DANGER,
            permitted(upload, type));
    }

    private void frame(int contentWidth, int contentHeight) {
        inner = Math.min(contentWidth, width - 2 * (PAD + GAP));
        left = (width - inner) / 2;
        top = (height - contentHeight) / 2;
        bottom = top + contentHeight;
    }

    private void zone(int id, int x, String key, boolean available) {
        buttons.add(new Control(id, x, top + HEADER, 100, 50, key, Style.ZONE, available));
    }

    private void icon(int id, int x, int y, int size) {
        String key = id == PREVIEW_MODE ? "" : KEY + (id == SLIM ? "skin_model.slim" : "skin_model.classic");
        buttons.add(new Control(id, x, y, size, size, key, Style.ICON, !busy()));
    }

    private void button(int id, int x, int y, int w, String key, Style style, boolean enabled) {
        buttons.add(new Control(id, x, y, w, PopupPalette.CONTROL_HEIGHT, key, style, enabled && !busy()));
    }

    public static String dropError() {
        return ClientPlatform.tr("wawelauth.gui.drop.image_error");
    }

    public boolean offer(File image) {
        if (image == null || type != null || dropped != null || !image.isFile() || !image.canRead()) return false;
        String name = image.getName()
            .toLowerCase(java.util.Locale.ROOT);
        if (!name.endsWith(".png") && !name.endsWith(".gif")) return false;
        if (!(name.endsWith(".png") && permitted(true, TextureType.SKIN)) && !permitted(true, TextureType.CAPE))
            return false;
        dropped = image;
        return true;
    }

    public void confirmReset(TextureType target) {
        if (!permitted(false, target)) return;
        reset = true;
        type = target;
        status = ClientPlatform.tr(KEY + (type == TextureType.SKIN ? "reset_skin_warning" : "remove_cape_warning"));
    }

    public void selected(TextureType target, File image) {
        dropped = null;
        type = target;
        file = image;
        slim = true;
        status = ClientPlatform.tr(KEY + "file_path", image.getAbsolutePath());
    }

    public void unavailable(Exception failure) {
        dropped = null;
        type = null;
        file = null;
        status = ClientPlatform.tr(KEY + "preview_unavailable", failure.getMessage());
        statusColor = PopupPalette.DANGER;
    }

    public boolean busy() {
        return pending != null;
    }

    public void submit() {
        if (busy() || type == null || !permitted(!reset, type) || (!reset && file == null)) return;
        statusColor = PopupPalette.TEXT_SECONDARY;
        try {
            if (!current.getAsBoolean()) {
                status = ClientPlatform.tr(KEY + "change_failed");
                statusColor = PopupPalette.DANGER;
                return;
            }
            status = ClientPlatform.tr(KEY + (reset ? "resetting" : offline ? "applying" : "uploading"));
            pending = reset ? manager.deleteTexture(account.getId(), type)
                : manager.uploadTexture(account.getId(), type, file, slim);
        } catch (RuntimeException e) {
            failed(e);
        }
    }

    public boolean completed() {
        if (pending == null || !pending.isDone()) return false;
        CompletableFuture<String> result = pending;
        pending = null;
        try {
            result.join();
            return true;
        } catch (RuntimeException e) {
            failed(e);
            return false;
        }
    }

    private void failed(RuntimeException e) {
        Throwable cause = e.getCause() == null ? e : e.getCause();
        status = ClientPlatform.tr("wawelauth.gui.common.failed_message", cause.getMessage());
        statusColor = PopupPalette.DANGER;
    }

    public String title() {
        String name = StandaloneManagerSelection.name(account);
        if (dropped != null) return ClientPlatform.tr("wawelauth.gui.drop.texture_title");
        if (type == null) return ClientPlatform.tr(KEY + "texture_title");
        boolean skin = type == TextureType.SKIN;
        if (reset) return ClientPlatform.tr(KEY + (skin ? "reset_skin_title" : "remove_cape_title"), name);
        String key = (offline ? "offline_set_" : "upload_") + (skin ? "skin_title" : "cape_title");
        return ClientPlatform.tr(KEY + key);
    }

}
