package industries.angelic.wawelauth.client.gui;

import java.io.File;
import java.util.concurrent.CompletableFuture;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.input.Keyboard;

import industries.angelic.wawelauth.api.WawelTextureResolver;
import industries.angelic.wawelauth.client.gui.PopupFrame.ButtonStyle;
import industries.angelic.wawelauth.client.render.animatedcape.AnimatedCapeTracker;
import industries.angelic.wawelauth.wawelclient.AccountActionPolicy;
import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.TextureUploadSupport;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelcore.data.SkinModel;
import industries.angelic.wawelauth.wawelcore.data.TextureType;

/** Bind a single editor, file selection, and confirmation to the same account throughout. */
final class StandaloneTextureScreen extends GuiScreen {

    private final StandaloneBackdrop backdrop = new StandaloneBackdrop();

    static final String KEY = "wawelauth.gui.account_manager.";
    private static final int BACK = 0, SKIN = 1, CAPE = 2, CONFIRM = 5, CLASSIC = 6, SLIM = 7;
    private static final int PREVIEW_MODE = 8;
    private static final int GAP = PopupFrame.FORM_GAP;
    private static final int PAD = PopupFrame.FORM_PADDING;
    private static final int HEADER = 14 + GAP;
    private static final int LINE = 10;
    private static final int MODEL_SIZE = 24;
    private static final int PANEL_HEIGHT = 92;
    private static final ResourceLocation SLIM_ICON = new ResourceLocation(
        "wawelauth",
        "textures/player_model_slim.png");
    private static final ResourceLocation CLASSIC_ICON = new ResourceLocation(
        "wawelauth",
        "textures/player_model_wide.png");
    private static final ResourceLocation CAPE_ICON = new ResourceLocation(
        "wawelauth",
        "textures/icon_player_cape.png");
    private static final ResourceLocation NONE_ICON = new ResourceLocation(
        "wawelauth",
        "textures/icon_player_none.png");

    private final WawelClient client = WawelClient.instance();
    private final ClientProvider provider;
    private final Runnable onClose;
    private final boolean offline;
    private final ClientAccount account;
    private TextureType type;
    private File file, dropped;
    private TextureUploadPreview preview;
    private boolean reset, slim, dispatchingClick, layoutPending;
    private boolean showCape = true;
    private CompletableFuture<String> pending;
    private String status = "";
    private int statusColor, left, top, inner, previewY, previewHeight, controls, bottom;

    StandaloneTextureScreen(ClientProvider provider, ClientAccount account, Runnable onClose) {
        this.provider = provider;
        this.account = account;
        this.onClose = onClose;
        offline = BuiltinProviders.isOfflineProvider(provider.getName());
    }

    private static TextureUploadSupport rights(ClientProvider provider, ClientAccount account) {
        if (provider == null || account == null
            || account.getProfileUuid() == null
            || !provider.getName()
                .equals(account.getProviderName()))
            return TextureUploadSupport.NONE;
        return WawelClient.instance()
            .getAccountManager()
            .peekUploadSupport(account.getId(), provider.getName());
    }

    /** Bits follow the manager's button order (set skin, set cape, reset skin, remove cape). */
    static int allowedActions(ClientProvider provider, ClientAccount account) {
        if (provider == null || account == null) return 0;
        TextureUploadSupport rights = rights(provider, account);
        TextureUploadSupport uploads = AccountActionPolicy.uploads(provider, rights);
        TextureUploadSupport resets = AccountActionPolicy.resets(provider, rights);
        return (uploads.skin() ? 1 : 0) | (uploads.cape() ? 2 : 0) | (resets.skin() ? 4 : 0) | (resets.cape() ? 8 : 0);
    }

    private boolean permitted(boolean upload, TextureType target) {
        TextureUploadSupport rights = rights(provider, account);
        TextureUploadSupport access = upload ? AccountActionPolicy.uploads(provider, rights)
            : AccountActionPolicy.resets(provider, rights);
        return target == TextureType.SKIN ? access.skin() : access.cape();
    }

    void confirmReset(TextureType target) {
        if (!permitted(false, target)) return;
        reset = true;
        type = target;
        status = GuiText.tr(KEY + (type == TextureType.SKIN ? "reset_skin_warning" : "remove_cape_warning"));
        statusColor = PopupFrame.TEXT_SECONDARY;
        Minecraft.getMinecraft()
            .displayGuiScreen(this);
    }

    @Override
    public void initGui() {
        if (dispatchingClick) {
            layoutPending = true;
            return;
        }
        layoutPending = false;
        buttonList.clear();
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
            frame(240, HEADER + LINE + GAP + PopupFrame.CONTROL_HEIGHT);
            previewY = top + HEADER;
            button(BACK, left, bottom - PopupFrame.CONTROL_HEIGHT, inner, "gui.cancel", ButtonStyle.NORMAL);
            return;
        }

        boolean upload = !reset;
        boolean skin = type == TextureType.SKIN;
        int modelRow = upload && skin ? MODEL_SIZE + GAP : 0;
        int fixed = HEADER + LINE + GAP + modelRow + PopupFrame.CONTROL_HEIGHT;
        previewHeight = upload ? Math.min(PANEL_HEIGHT, height - 2 * (PAD + GAP) - fixed - GAP) : 0;
        frame(upload ? 240 : 210, fixed + (upload ? previewHeight + GAP : 0));
        previewY = top + HEADER;
        controls = bottom - PopupFrame.CONTROL_HEIGHT;
        if (upload)
            buttonList.add(new PreviewButton(PREVIEW_MODE, left + inner - 25, previewY + previewHeight - 26, 22));
        if (upload && skin) {
            buttonList.add(new PreviewButton(SLIM, left + 64, controls - modelRow, MODEL_SIZE));
            buttonList.add(new PreviewButton(CLASSIC, left + 93, controls - modelRow, MODEL_SIZE));
        }
        int half = (inner - GAP) / 2;
        button(BACK, left, controls, half, "gui.cancel", ButtonStyle.NORMAL);
        String action = upload ? KEY + (offline ? "apply" : "upload")
            : skin ? "wawelauth.gui.common.reset" : KEY + "remove_cape_short";
        button(
            CONFIRM,
            left + half + GAP,
            controls,
            half,
            action,
            upload ? ButtonStyle.PRIMARY : ButtonStyle.DANGER).enabled = permitted(upload, type);
        if (pending != null) for (Object b : buttonList) ((GuiButton) b).enabled = false;
    }

    private void frame(int contentWidth, int contentHeight) {
        inner = Math.min(contentWidth, width - 2 * (PAD + GAP));
        left = (width - inner) / 2;
        top = (height - contentHeight) / 2;
        bottom = top + contentHeight;
    }

    private void zone(int id, int x, String key, boolean available) {
        GuiButton zone = new GuiButton(id, x, top + HEADER, 100, 50, GuiText.tr(key)) {

            @Override
            public void drawButton(Minecraft game, int mouseX, int mouseY) {
                if (!visible) return;
                boolean hover = field_146123_n = mousePressed(game, mouseX, mouseY);
                int accent = enabled ? PopupFrame.accent() : PopupFrame.FIELD_EDGE;
                int fill = (accent & 0x00FFFFFF) | (hover ? 0x66000000 : 0x22000000);
                drawRect(xPosition, yPosition, xPosition + width, yPosition + height, fill);
                drawRect(xPosition, yPosition + height - 1, xPosition + width, yPosition + height, accent);
                int color = !enabled ? PopupFrame.TEXT_DISABLED
                    : hover ? PopupFrame.TEXT_PRIMARY : PopupFrame.TEXT_BUTTON_IDLE;
                game.fontRenderer.drawString(
                    displayString,
                    xPosition + (width - game.fontRenderer.getStringWidth(displayString)) / 2,
                    yPosition + (height - 8) / 2,
                    color);
            }
        };
        zone.enabled = available;
        buttonList.add(zone);
    }

    private final class PreviewButton extends GuiButton {

        PreviewButton(int id, int x, int y, int size) {
            super(id, x, y, size, size, "");
        }

        String tooltip() {
            if (id == PREVIEW_MODE) return GuiText.tr(KEY + (showCape ? "preview_cape" : "preview_none"));
            return GuiText.tr(KEY + (id == SLIM ? "skin_model.slim" : "skin_model.classic"));
        }

        @Override
        public void drawButton(Minecraft game, int mouseX, int mouseY) {
            if (!visible) return;
            boolean hover = field_146123_n = mousePressed(game, mouseX, mouseY);
            int bg = hover ? PopupFrame.BUTTON_HOVER : PopupFrame.BUTTON_IDLE;
            drawRect(xPosition, yPosition, xPosition + width, yPosition + height, bg);
            if (id == PREVIEW_MODE) {
                PopupFrame.texture(
                    showCape ? CAPE_ICON : NONE_ICON,
                    xPosition + 2,
                    yPosition + 2,
                    18,
                    18,
                    hover ? PopupFrame.TEXT_PRIMARY : PopupFrame.TEXT_BUTTON_IDLE);
            } else {
                boolean selected = slim == (id == SLIM);
                PopupFrame.texture(
                    id == SLIM ? SLIM_ICON : CLASSIC_ICON,
                    xPosition + 6,
                    yPosition - 1,
                    12,
                    24,
                    selected || hover ? PopupFrame.TEXT_PRIMARY : 0xFF686868);
                if (selected) drawRect(
                    xPosition,
                    yPosition + height - 1,
                    xPosition + width,
                    yPosition + height,
                    PopupFrame.accent());
            }
        }
    }

    private PopupFrame.Button button(int id, int x, int y, int w, String key, ButtonStyle style) {
        PopupFrame.Button button = new PopupFrame.Button(id, x, y, w, GuiText.tr(key), style);
        buttonList.add(button);
        return button;
    }

    /** A native file drop never applies an image. Choose its purpose, then use the usual preview. */
    void offer(File image) {
        if (image == null || type != null || dropped != null || !image.isFile() || !image.canRead()) return;
        String name = image.getName()
            .toLowerCase(java.util.Locale.ROOT);
        if (!name.endsWith(".png") && !name.endsWith(".gif")) return;
        if (!(name.endsWith(".png") && permitted(true, TextureType.SKIN)) && !permitted(true, TextureType.CAPE)) return;
        dropped = image;
        if (Minecraft.getMinecraft().currentScreen == this) initGui();
        else Minecraft.getMinecraft()
            .displayGuiScreen(this);
    }

    void selected(TextureType selected, File image) {
        if (!permitted(true, selected)) return;
        try {
            preview = TextureUploadPreview.create(image, selected);
            type = selected;
            file = image;
            slim = true;
            showCape = true;
            status = GuiText.tr(KEY + "file_path", image.getAbsolutePath());
            statusColor = PopupFrame.TEXT_SECONDARY;
        } catch (Exception ex) {
            status = GuiText.tr(KEY + "preview_unavailable", ex.getMessage());
            statusColor = PopupFrame.DANGER;
        }
        Minecraft game = Minecraft.getMinecraft();
        if (game.currentScreen == this) initGui();
        else game.displayGuiScreen(this);
    }

    private void submit() {
        if (type == null || !permitted(!reset, type)) return;
        if (!reset && (preview == null || file == null)) return;
        status = GuiText.tr(KEY + (reset ? "resetting" : offline ? "applying" : "uploading"));
        statusColor = PopupFrame.TEXT_SECONDARY;
        try {
            pending = reset ? client.getAccountManager()
                .deleteTexture(account.getId(), type)
                : client.getAccountManager()
                    .uploadTexture(account.getId(), type, file, slim);
            initGui();
        } catch (RuntimeException e) {
            failed(e);
        }
    }

    @Override
    public void updateScreen() {
        if (preview != null) preview.tick();
        if (pending == null || !pending.isDone()) return;
        CompletableFuture<String> result = pending;
        pending = null;
        try {
            result.join();
            client.getTextureResolver()
                .invalidate(account.getProfileUuid());
            if (!offline) AnimatedCapeTracker.remove(account.getProfileUuid());
            onClose.run();
        } catch (RuntimeException e) {
            failed(e);
        }
    }

    private void failed(RuntimeException e) {
        Throwable cause = e.getCause() == null ? e : e.getCause();
        status = GuiText.tr("wawelauth.gui.common.failed_message", cause.getMessage());
        statusColor = PopupFrame.DANGER;
        initGui();
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        // GuiScreen continues iterating buttonList after the handler. Keep the drop click out of the new preview.
        dispatchingClick = true;
        try {
            super.mouseClicked(x, y, button);
        } finally {
            dispatchingClick = false;
            if (layoutPending && mc.currentScreen == this) initGui();
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (!button.enabled || pending != null) return;
        switch (button.id) {
            case BACK -> onClose.run();
            case SKIN, CAPE -> {
                TextureType target = button.id == SKIN ? TextureType.SKIN : TextureType.CAPE;
                if (dropped == null || !permitted(true, target)) return;
                File image = dropped;
                dropped = null;
                selected(target, image);
            }
            case PREVIEW_MODE -> showCape = !showCape;
            case CLASSIC, SLIM -> {
                slim = button.id == SLIM;
                initGui();
            }
            case CONFIRM -> submit();
        }
    }

    @Override
    protected void keyTyped(char character, int key) {
        if (key == Keyboard.KEY_ESCAPE && pending == null) onClose.run();
    }

    private String title(String name) {
        if (dropped != null) return GuiText.tr("wawelauth.gui.drop.texture_title");
        if (type == null) return GuiText.tr(KEY + "texture_title");
        boolean skin = type == TextureType.SKIN;
        if (reset) return GuiText.tr(KEY + (skin ? "reset_skin_title" : "remove_cape_title"), name);
        String key = (offline ? "offline_set_" : "upload_") + (skin ? "skin_title" : "cape_title");
        return GuiText.tr(KEY + key);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float ticks) {
        backdrop.draw(this);
        PopupFrame.draw(left - PAD, top - PAD, inner + 2 * PAD, bottom - top + 2 * PAD);
        String name = StandaloneManagerSelection.name(account);
        String title = GuiText.ellipsizeToPixelWidth(title(name), inner);
        int titleX = dropped == null ? left : left + (inner - fontRendererObj.getStringWidth(title)) / 2;
        fontRendererObj.drawString(title, titleX, top + 3, PopupFrame.THEME_LIGHTER);

        String tooltip = null;
        if (dropped == null) {
            if (preview != null) drawPreview(name, mouseX, mouseY);
            int statusY = previewY + (preview == null ? 0 : previewHeight + GAP);
            PopupFrame.text(GuiText.ellipsizeToPixelWidth(status, inner - 4), left, statusY + 1.5f, .8f, statusColor);
            if (mouseY >= statusY && mouseY < statusY + LINE && mouseX >= left && mouseX < left + inner)
                tooltip = status;
        }
        super.drawScreen(mouseX, mouseY, ticks);
        for (Object button : buttonList)
            if (button instanceof PreviewButton icon && icon.mousePressed(mc, mouseX, mouseY)) tooltip = icon.tooltip();
        if (tooltip != null) drawHoveringText(
            fontRendererObj.listFormattedStringToWidth(tooltip, width / 2 - 16),
            mouseX,
            mouseY,
            fontRendererObj);
    }

    private void drawPreview(String name, int mouseX, int mouseY) {
        drawRect(left, previewY, left + inner, previewY + previewHeight, 0x50000000);
        WawelTextureResolver textures = client.getTextureResolver();
        boolean skin = type == TextureType.SKIN;
        ResourceLocation body = skin ? preview.getLocation()
            : textures.getSkin(account.getProfileUuid(), name, provider, false);
        ResourceLocation cape = skin ? textures.getCape(account.getProfileUuid(), name, provider, false)
            : preview.getLocation();
        SkinModel model = skin ? (slim ? SkinModel.SLIM : SkinModel.CLASSIC)
            : textures.getResolvedSkinModel(account.getProfileUuid(), provider);
        StandaloneManagerPreview.draw(
            body,
            showCape ? cape : null,
            model == null ? account.getLocalSkinModel() : model,
            left,
            previewY,
            inner,
            previewHeight,
            mouseX,
            mouseY);
        if (skin) PopupFrame.text(
            GuiText.ellipsizeToPixelWidth(GuiText.tr(KEY + "skin_model") + ":", 72),
            left,
            controls - GAP - 15.5f,
            .8f,
            PopupFrame.TEXT_SECONDARY);
    }

    @Override
    public void onGuiClosed() {
        if (preview != null) preview.close();
        preview = null;
    }

    final StandaloneBackdrop backdrop() {
        return backdrop;
    }
}
