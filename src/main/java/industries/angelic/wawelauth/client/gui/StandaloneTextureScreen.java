package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.client.gui.TextureEditor.*;

import java.io.File;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.input.Keyboard;

import industries.angelic.wawelauth.api.WawelTextureResolver;
import industries.angelic.wawelauth.client.gui.PopupFrame.ButtonStyle;
import industries.angelic.wawelauth.client.render.animatedcape.AnimatedCapeTracker;
import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelcore.data.SkinModel;
import industries.angelic.wawelauth.wawelcore.data.TextureType;

/** Bind a single editor, file selection, and confirmation to the same account throughout. */
final class StandaloneTextureScreen extends GuiScreen {

    private final StandaloneBackdrop backdrop = new StandaloneBackdrop();

    private static final ResourceLocation SLIM_ICON = new ResourceLocation(
        "wawelauth",
        "textures/player_model_slim.png");
    private static final ResourceLocation CLASSIC_ICON = new ResourceLocation(
        "wawelauth",
        "textures/player_model_wide.png");

    private final WawelClient client = WawelClient.instance();
    private final ClientProvider provider;
    private final Runnable onClose;
    private final boolean offline;
    private final ClientAccount account;
    private final TextureEditor draft;
    private TextureUploadPreview preview;
    private boolean dispatchingClick, layoutPending;
    private final StandaloneManagerPreview playerPreview = new StandaloneManagerPreview();

    StandaloneTextureScreen(ClientProvider provider, ClientAccount account, Runnable onClose) {
        this.provider = provider;
        this.account = account;
        this.onClose = onClose;
        draft = new TextureEditor(
            client.getAccountManager(),
            provider,
            account,
            () -> WawelClient.instance() == client && ManagerPanel.sameAccount(
                account,
                client.getAccountManager()
                    .getAccount(account.getId()))
                && StandaloneManagerSelection.sameProvider(
                    provider,
                    client.getProviderRegistry()
                        .getProvider(provider.getName())));
        offline = BuiltinProviders.isOfflineProvider(provider.getName());
    }

    void confirmReset(TextureType target) {
        draft.confirmReset(target);
        if (draft.type != null) Minecraft.getMinecraft()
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
        draft.layout(width, height);
        for (TextureEditor.Control item : draft.buttons) {
            if (item.style == Style.ZONE) zone(item.id, item.x, item.key, item.enabled);
            else if (item.style == Style.ICON) {
                GuiButton icon = new PreviewButton(item.id, item.x, item.y, item.width);
                icon.enabled = item.enabled;
                buttonList.add(icon);
            } else button(
                item.id,
                item.x,
                item.y,
                item.width,
                item.key,
                ButtonStyle.valueOf(item.style.name())).enabled = item.enabled;
        }
    }

    private void zone(int id, int x, String key, boolean available) {
        GuiButton zone = new GuiButton(id, x, draft.top + HEADER, 100, 50, GuiText.tr(key)) {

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
            if (id == PREVIEW_MODE) return GuiText.tr(
                playerPreview.mode()
                    .translationKey());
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
                    playerPreview.icon(),
                    xPosition + 2,
                    yPosition + 2,
                    18,
                    18,
                    hover ? PopupFrame.TEXT_PRIMARY : PopupFrame.TEXT_BUTTON_IDLE);
            } else {
                boolean selected = draft.slim == (id == SLIM);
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
        if (!draft.offer(image)) return;
        if (Minecraft.getMinecraft().currentScreen == this) initGui();
        else Minecraft.getMinecraft()
            .displayGuiScreen(this);
    }

    void selected(TextureType selected, File image) {
        if (!draft.permitted(true, selected)) return;
        try {
            preview = TextureUploadPreview.create(image, selected);
            draft.selected(selected, image);
            playerPreview.beginUpload(selected == TextureType.SKIN);
        } catch (Exception ex) {
            draft.unavailable(ex);
        }
        Minecraft game = Minecraft.getMinecraft();
        if (game.currentScreen == this) initGui();
        else game.displayGuiScreen(this);
    }

    @Override
    public void updateScreen() {
        if (preview != null) preview.tick();
        if (!draft.busy()) return;
        if (draft.completed()) {
            client.getTextureResolver()
                .invalidate(account.getProfileUuid());
            if (!offline) AnimatedCapeTracker.remove(account.getProfileUuid());
            onClose.run();
        } else if (!draft.busy()) initGui();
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
        if (!button.enabled || draft.busy()) return;
        switch (button.id) {
            case BACK -> onClose.run();
            case SKIN, CAPE -> {
                TextureType target = button.id == SKIN ? TextureType.SKIN : TextureType.CAPE;
                if (draft.dropped == null || !draft.permitted(true, target)) return;
                File image = draft.dropped;
                draft.dropped = null;
                selected(target, image);
            }
            case PREVIEW_MODE -> playerPreview.cycle();
            case CLASSIC, SLIM -> {
                draft.slim = button.id == SLIM;
                initGui();
            }
            case CONFIRM -> {
                draft.submit();
                initGui();
            }
        }
    }

    @Override
    protected void keyTyped(char character, int key) {
        if (key == Keyboard.KEY_ESCAPE && !draft.busy()) onClose.run();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float ticks) {
        backdrop.draw(this);
        PopupFrame.draw(draft.left - PAD, draft.top - PAD, draft.inner + 2 * PAD, draft.bottom - draft.top + 2 * PAD);
        String name = StandaloneManagerSelection.name(account);
        String title = GuiText.ellipsizeToPixelWidth(draft.title(), draft.inner);
        int titleX = draft.dropped == null ? draft.left
            : draft.left + (draft.inner - fontRendererObj.getStringWidth(title)) / 2;
        fontRendererObj.drawString(title, titleX, draft.top + 3, PopupFrame.THEME_LIGHTER);

        String tooltip = null;
        if (draft.dropped == null) {
            if (preview != null) drawPreview(name, mouseX, mouseY);
            int statusY = draft.previewY + (preview == null ? 0 : draft.previewHeight + GAP);
            PopupFrame.text(
                GuiText.ellipsizeToPixelWidth(draft.status, draft.inner - 4),
                draft.left,
                statusY + 1.5f,
                .8f,
                draft.statusColor);
            if (mouseY >= statusY && mouseY < statusY + LINE
                && mouseX >= draft.left
                && mouseX < draft.left + draft.inner) tooltip = draft.status;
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
        drawRect(
            draft.left,
            draft.previewY,
            draft.left + draft.inner,
            draft.previewY + draft.previewHeight,
            0x50000000);
        WawelTextureResolver textures = client.getTextureResolver();
        boolean skin = draft.type == TextureType.SKIN;
        ResourceLocation body = skin ? preview.getLocation()
            : textures.getSkin(account.getProfileUuid(), name, provider, false);
        ResourceLocation cape = skin ? textures.getCape(account.getProfileUuid(), name, provider, false)
            : preview.getLocation();
        SkinModel model = skin ? (draft.slim ? SkinModel.SLIM : SkinModel.CLASSIC)
            : textures.getResolvedSkinModel(account.getProfileUuid(), provider);
        playerPreview.drawUpload(
            account,
            body,
            cape,
            model == null ? account.getLocalSkinModel() : model,
            draft.left,
            draft.previewY,
            draft.inner,
            draft.previewHeight,
            mouseX,
            mouseY);
        if (skin) PopupFrame.text(
            GuiText.ellipsizeToPixelWidth(GuiText.tr(KEY + "skin_model") + ":", 72),
            draft.left,
            draft.controls - GAP - 15.5f,
            .8f,
            PopupFrame.TEXT_SECONDARY);
    }

    @Override
    public void onGuiClosed() {
        playerPreview.endUpload();
        if (preview != null) preview.close();
        preview = null;
    }

    final StandaloneBackdrop backdrop() {
        return backdrop;
    }
}
