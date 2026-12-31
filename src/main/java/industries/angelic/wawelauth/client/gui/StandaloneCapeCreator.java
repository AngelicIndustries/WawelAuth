package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.client.gui.CapeEditor.*;

import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import industries.angelic.wawelauth.api.WawelTextureResolver;
import industries.angelic.wawelauth.client.capecreator.CapeCreator;
import industries.angelic.wawelauth.client.capecreator.CapeExport;
import industries.angelic.wawelauth.client.capecreator.CapePreviewTexture;
import industries.angelic.wawelauth.client.gui.PopupFrame.ButtonStyle;
import industries.angelic.wawelauth.client.render.animatedcape.AnimatedCapeTracker;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelcore.data.SkinModel;

/** Edit and export a cape even if there is no selected account. */
final class StandaloneCapeCreator extends GuiScreen {

    private final StandaloneBackdrop backdrop;
    private final ClientProvider provider;
    private final ClientAccount account;
    private final Runnable back;
    private final CapeEditor editor;
    private final CapeCreator creator;
    private final CapePreviewTexture previewTexture = new CapePreviewTexture();
    private boolean started, dragging, openingColor;
    private GuiButton previewMode;
    private final StandaloneManagerPreview playerPreview = new StandaloneManagerPreview();
    private int x, y, inner;
    private PopupFrame.Button image, background, clear, apng, gif, save, apply;

    StandaloneCapeCreator(GuiScreen parent, ClientProvider provider, ClientAccount account, Runnable back) {
        this.backdrop = new StandaloneBackdrop(parent);
        this.provider = provider;
        this.account = account;
        this.back = back;
        WawelClient client = WawelClient.instance();
        editor = new CapeEditor(
            client.getAccountManager(),
            client.getDataDir(),
            account,
            Minecraft.getMinecraft()::func_152344_a,
            () -> Minecraft.getMinecraft().currentScreen == this,
            () -> account != null && client == WawelClient.instance()
                && ManagerPanel.sameAccount(
                    account,
                    client.getAccountManager()
                        .getAccount(account.getId()))
                && StandaloneManagerSelection.sameProvider(
                    provider,
                    client.getProviderRegistry()
                        .getProvider(provider.getName())),
            previewTexture::show,
            () -> {
                client.getTextureResolver()
                    .invalidate(account.getProfileUuid());
                if (!industries.angelic.wawelauth.wawelclient.BuiltinProviders
                    .isOfflineProvider(account.getProviderName())) AnimatedCapeTracker.remove(account.getProfileUuid());
            });
        creator = editor.creator;
    }

    @Override
    public void initGui() {
        buttonList.clear();
        inner = Math.min(416, width - 8) - 2 * PAD;
        x = (width - inner) / 2;
        y = (height - HEIGHT) / 2 + 27;
        dragging = false;
        editor.closed = false;
        image = button(IMAGE, 62, 0, 52, GuiText.tr(KEY + "choose"));
        background = button(BACKGROUND, 62, STEP, 52, GuiText.tr(KEY + "choose"));
        clear = button(CLEAR, 194, STEP, 16, "x");
        buttonList.add(new GuiButton(COLOR, x + 62, y + 47, 30, 14, "") {

            @Override
            public void drawButton(Minecraft game, int mx, int my) {
                drawRect(x + 62, y + 47, x + 92, y + 61, mousePressed(game, mx, my) ? 0xFFFFFFFF : 0xFF000000);
                drawRect(x + 63, y + 48, x + 91, y + 60, 0xFF000000 | creator.getColor());
            }
        });
        buttonList.add(new GuiButton(ELYTRA, x, y + 4 * STEP, 210, 16, "") {

            @Override
            public void drawButton(Minecraft game, int mx, int my) {
                int top = y + 4 * STEP + 3;
                drawRect(x, top, x + 9, top + 9, 0xFFFFFFFF);
                drawRect(x + 1, top + 1, x + 8, top + 8, 0xFF1A1A1A);
                if (creator.isOnElytra()) drawRect(x + 2, top + 2, x + 7, top + 7, 0xFFFFFFFF);
                game.fontRenderer.drawString(
                    GuiText.ellipsizeToPixelWidth(GuiText.tr(KEY + "elytra"), 196),
                    x + 14,
                    top + 1,
                    creator.isOnElytra() ? PopupFrame.THEME_LIGHTER : PopupFrame.TEXT_SECONDARY);
            }
        });
        apng = button(APNG, 62, 5 * STEP, 40, "APNG");
        gif = button(GIF, 106, 5 * STEP, 40, "GIF");
        previewMode = new GuiButton(PREVIEW_MODE, x + inner - 25, y + 106, 22, 22, "") {

            @Override
            public void drawButton(Minecraft game, int mx, int my) {
                boolean hover = mousePressed(game, mx, my);
                drawRect(
                    xPosition,
                    yPosition,
                    xPosition + width,
                    yPosition + height,
                    hover ? PopupFrame.BUTTON_HOVER : PopupFrame.BUTTON_IDLE);
                PopupFrame.texture(
                    playerPreview.icon(),
                    xPosition + 2,
                    yPosition + 2,
                    18,
                    18,
                    hover ? PopupFrame.TEXT_PRIMARY : PopupFrame.TEXT_BUTTON_IDLE);
            }
        };
        buttonList.add(previewMode);
        int footer = y + 158;
        buttonList.add(
            new PopupFrame.Button(
                CLOSE,
                x + inner - 60,
                footer,
                60,
                GuiText.tr("wawelauth.gui.common.close"),
                ButtonStyle.NORMAL));
        buttonList.add(
            save = new PopupFrame.Button(
                SAVE,
                x + inner - 240,
                footer,
                84,
                GuiText.tr(KEY + "save"),
                ButtonStyle.PRIMARY));
        buttonList.add(
            apply = new PopupFrame.Button(
                APPLY,
                x + inner - 150,
                footer,
                84,
                GuiText.tr(KEY + "upload"),
                ButtonStyle.NORMAL));
        if (!started) {
            editor.probeUpload();
            started = true;
        }
        if (previewTexture.getLocation() == null) editor.requestPreview();
        updateButtons();
    }

    private PopupFrame.Button button(int id, int dx, int dy, int width, String label) {
        PopupFrame.Button button = new PopupFrame.Button(id, x + dx, y + dy, width, 16, label, ButtonStyle.NORMAL);
        buttonList.add(button);
        return button;
    }

    private void updateButtons() {
        image.enabled = background.enabled = !editor.busy;
        clear.visible = creator.getBackgroundName() != null;
        apng.selected = editor.saveFormat == CapeExport.Format.APNG;
        gif.selected = !apng.selected;
        save.enabled = apply.enabled = editor.canExport();
        apply.visible = editor.uploadInfo != null && editor.uploadInfo.isAllowed();
        if (apply.visible) apply.displayString = GuiText.tr(KEY + (editor.uploadInfo.isOffline() ? "set" : "upload"));
        save.xPosition = x + inner - (apply.visible ? 240 : 150);
    }

    @Override
    public void onGuiClosed() {
        if (!openingColor) releasePreview();
    }

    void releasePreview() {
        editor.closed = true;
        previewTexture.delete();
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        switch (button.id) {
            case CLOSE:
                back.run();
                break;
            case IMAGE:
                editor.chooseImage();
                break;
            case BACKGROUND:
                editor.chooseBackground();
                break;
            case COLOR:
                openingColor = true;
                try {
                    mc.displayGuiScreen(new StandaloneCapeColorPicker(this, creator.getColor(), editor::colorPicked));
                } finally {
                    openingColor = false;
                }
                break;
            case CLEAR:
                creator.clearBackground();
                editor.requestPreview();
                break;
            case ELYTRA:
                creator.setOnElytra(!creator.isOnElytra());
                editor.requestPreview();
                break;
            case APNG:
                editor.saveFormat = CapeExport.Format.APNG;
                break;
            case GIF:
                editor.saveFormat = CapeExport.Format.GIF;
                break;
            case PREVIEW_MODE:
                playerPreview.cycle();
                break;
            case SAVE:
                if (editor.canExport()) editor.save();
                break;
            case APPLY:
                if (editor.canExport()) editor.upload();
                break;
        }
    }

    @Override
    protected void keyTyped(char c, int key) {
        if (key == Keyboard.KEY_ESCAPE) back.run();
    }

    @Override
    protected void mouseClicked(int mx, int my, int button) {
        dragging = button == 0 && mx >= x + 62 && mx < x + 154 && my >= y + 69 && my < y + 85;
        if (dragging) editor.scale(mx - x);
        else super.mouseClicked(mx, my, button);
    }

    private void label(String key, int row) {
        fontRendererObj.drawString(
            GuiText.ellipsizeToPixelWidth(GuiText.tr(KEY + key), 60),
            x,
            y + 4 + STEP * row,
            PopupFrame.TEXT_SECONDARY);
    }

    private static void small(String value, int x, int y, int width) {
        PopupFrame
            .text(GuiText.ellipsizeToPixelWidth(value, (int) (width / .8f)), x, y, .8f, PopupFrame.TEXT_SECONDARY);
    }

    @Override
    public void drawScreen(int mx, int my, float ticks) {
        backdrop.draw(this);
        PopupFrame.draw(x - PAD, y - 27, inner + 2 * PAD, HEIGHT);
        if (dragging && Mouse.isButtonDown(0)) editor.scale(mx - x);
        else dragging = false;
        updateButtons();
        fontRendererObj.drawString(GuiText.tr(KEY + "title"), x, y - 15, PopupFrame.THEME_LIGHTER);
        label("image", 0);
        label("background", 1);
        label("color", 2);
        label("scale", 3);
        label("format", 5);
        String source = creator.hasImage()
            ? GuiText.tr(KEY + "image_info", creator.getImageName(), creator.getFrameCount())
            : GuiText.tr(KEY + "no_image");
        String backgroundName = clear.visible ? creator.getBackgroundName() : GuiText.tr(KEY + "no_background");
        small(source, x + 118, y + 5, 92);
        small(backgroundName, x + 118, y + 28, 74);
        fontRendererObj.drawString(
            String.format(Locale.ROOT, "#%06X", creator.getColor()),
            x + 98,
            y + 50,
            PopupFrame.TEXT_SECONDARY);
        drawRect(x + 62, y + 77, x + 154, y + 78, 0xFFFFFFFF);
        int knob = x + 62
            + Math.round(
                88f * (creator.getScale() - CapeCreator.MIN_SCALE) / (CapeCreator.MAX_SCALE - CapeCreator.MIN_SCALE));
        drawRect(knob, y + 71, knob + 4, y + 83, 0xFFFFFFFF);
        small(CapeCreator.sizeLabel(creator.getScale()), x + 160, y + 74, 50);
        small(editor.statusLine(), x, y + 140, inner);
        drawPreview(mx, my);
        super.drawScreen(mx, my, ticks);
        String tooltip = null;
        if (clear.mousePressed(mc, mx, my)) tooltip = GuiText.tr(KEY + "clear_background");
        else if (previewMode.mousePressed(mc, mx, my)) tooltip = GuiText.tr(
            playerPreview.mode()
                .translationKey());
        else if (apng.mousePressed(mc, mx, my)) tooltip = GuiText.tr(KEY + "format_apng");
        else if (gif.mousePressed(mc, mx, my)) tooltip = GuiText.tr(KEY + "format_gif");
        else if (mx >= x && mx < x + inner && my >= y + 138 && my < y + 148) tooltip = editor.statusLine();
        else if (mx >= x + 118 && mx < x + 210 && my >= y && my < y + 16) tooltip = source;
        else if (mx >= x + 118 && mx < x + 192 && my >= y + STEP && my < y + STEP + 16) tooltip = backgroundName;
        if (tooltip != null && !tooltip.isEmpty()) drawHoveringText(
            fontRendererObj.listFormattedStringToWidth(tooltip, Math.min(230, width / 2 - 30)),
            mx,
            my,
            fontRendererObj);
    }

    private void drawPreview(int mx, int my) {
        if (previewTexture.getLocation() != null) previewTexture.tick();
        ResourceLocation skin = null;
        SkinModel model = null;
        if (provider != null && account != null && account.getProfileUuid() != null) {
            WawelTextureResolver textures = WawelClient.instance()
                .getTextureResolver();
            skin = textures
                .getSkin(account.getProfileUuid(), StandaloneManagerSelection.name(account), provider, false);
            model = textures.getResolvedSkinModel(account.getProfileUuid(), provider);
            if (model == null) model = account.getLocalSkinModel();
        }
        drawRect(x + PREVIEW, y, x + inner, y + 132, 0x50000000);
        playerPreview.drawCreator(
            account,
            skin,
            previewTexture.getLocation(),
            model,
            x + PREVIEW,
            y,
            inner - PREVIEW,
            132,
            mx,
            my);
    }

}
