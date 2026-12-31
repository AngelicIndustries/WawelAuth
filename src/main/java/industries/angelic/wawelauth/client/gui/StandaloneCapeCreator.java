package industries.angelic.wawelauth.client.gui;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.api.WawelTextureResolver;
import industries.angelic.wawelauth.client.capecreator.CapeCreator;
import industries.angelic.wawelauth.client.capecreator.CapeExport;
import industries.angelic.wawelauth.client.capecreator.CapePreviewTexture;
import industries.angelic.wawelauth.client.capecreator.CapeSource;
import industries.angelic.wawelauth.client.gui.PopupFrame.ButtonStyle;
import industries.angelic.wawelauth.client.render.animatedcape.AnimatedCapeTracker;
import industries.angelic.wawelauth.wawelclient.CapeUploadInfo;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelcore.data.SkinModel;
import industries.angelic.wawelauth.wawelcore.data.TextureType;

/** Edit and export a cape even if there is no selected account. */
final class StandaloneCapeCreator extends GuiScreen {

    private static final String KEY = "wawelauth.gui.cape_creator.";
    private static final int CLOSE = 0, IMAGE = 1, BACKGROUND = 2, COLOR = 3, CLEAR = 4, ELYTRA = 5, APNG = 6, GIF = 7,
        SAVE = 8, APPLY = 9, PREVIEW_MODE = 10;
    private static final ResourceLocation CAPE_ICON = new ResourceLocation(
        "wawelauth",
        "textures/icon_player_cape.png");
    private static final ResourceLocation NONE_ICON = new ResourceLocation(
        "wawelauth",
        "textures/icon_player_none.png");
    private static final int HEIGHT = 212, PAD = 9, STEP = 23, PREVIEW = 218;
    private final StandaloneBackdrop backdrop;
    private final ClientProvider provider;
    private final ClientAccount account;
    private final Runnable back;
    private final CapeCreator creator = new CapeCreator();
    private final CapePreviewTexture previewTexture = new CapePreviewTexture();
    private CapeUploadInfo uploadInfo;
    private CapeExport.Format saveFormat = CapeExport.Format.APNG;
    private File lastDirectory;
    private String status = "";
    private boolean busy, previewRunning, previewDirty, closed, started, dragging, openingColor;
    private GuiButton previewMode;
    private boolean showCape = true;
    private int x, y, inner;
    private PopupFrame.Button image, background, clear, apng, gif, save, apply;

    StandaloneCapeCreator(GuiScreen parent, ClientProvider provider, ClientAccount account, Runnable back) {
        this.backdrop = new StandaloneBackdrop(parent);
        this.provider = provider;
        this.account = account;
        this.back = back;
    }

    @Override
    public void initGui() {
        buttonList.clear();
        inner = Math.min(416, width - 8) - 2 * PAD;
        x = (width - inner) / 2;
        y = (height - HEIGHT) / 2 + 27;
        dragging = false;
        closed = false;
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
                    showCape ? CAPE_ICON : NONE_ICON,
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
            probeUpload();
            started = true;
        }
        if (previewTexture.getLocation() == null) requestPreview();
        updateButtons();
    }

    private PopupFrame.Button button(int id, int dx, int dy, int width, String label) {
        PopupFrame.Button button = new PopupFrame.Button(id, x + dx, y + dy, width, 16, label, ButtonStyle.NORMAL);
        buttonList.add(button);
        return button;
    }

    private void updateButtons() {
        image.enabled = background.enabled = !busy;
        clear.visible = creator.getBackgroundName() != null;
        apng.selected = saveFormat == CapeExport.Format.APNG;
        gif.selected = !apng.selected;
        save.enabled = apply.enabled = canExport();
        apply.visible = uploadInfo != null && uploadInfo.isAllowed();
        if (apply.visible) apply.displayString = GuiText.tr(KEY + (uploadInfo.isOffline() ? "set" : "upload"));
        save.xPosition = x + inner - (apply.visible ? 240 : 150);
    }

    @Override
    public void onGuiClosed() {
        if (!openingColor) releasePreview();
    }

    void releasePreview() {
        closed = true;
        previewTexture.delete();
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        switch (button.id) {
            case CLOSE:
                back.run();
                break;
            case IMAGE:
                chooseImage();
                break;
            case BACKGROUND:
                chooseBackground();
                break;
            case COLOR:
                openingColor = true;
                try {
                    mc.displayGuiScreen(new StandaloneCapeColorPicker(this, creator.getColor(), this::colorPicked));
                } finally {
                    openingColor = false;
                }
                break;
            case CLEAR:
                creator.clearBackground();
                requestPreview();
                break;
            case ELYTRA:
                creator.setOnElytra(!creator.isOnElytra());
                requestPreview();
                break;
            case APNG:
                saveFormat = CapeExport.Format.APNG;
                break;
            case GIF:
                saveFormat = CapeExport.Format.GIF;
                break;
            case PREVIEW_MODE:
                showCape = !showCape;
                break;
            case SAVE:
                if (canExport()) save();
                break;
            case APPLY:
                if (canExport()) upload();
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
        if (dragging) scale(mx);
        else super.mouseClicked(mx, my, button);
    }

    private void scale(int mx) {
        float fraction = Math.max(0, Math.min(1, (mx - x - 64) / 88f));
        int scale = CapeCreator.MIN_SCALE + Math.round(fraction * (CapeCreator.MAX_SCALE - CapeCreator.MIN_SCALE));
        if (scale != creator.getScale()) {
            creator.setScale(scale);
            requestPreview();
        }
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
        if (dragging && Mouse.isButtonDown(0)) scale(mx);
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
        small(statusLine(), x, y + 140, inner);
        drawPreview(mx, my);
        super.drawScreen(mx, my, ticks);
        String tooltip = null;
        if (clear.mousePressed(mc, mx, my)) tooltip = GuiText.tr(KEY + "clear_background");
        else if (previewMode.mousePressed(mc, mx, my))
            tooltip = GuiText.tr(StandaloneTextureScreen.KEY + (showCape ? "preview_cape" : "preview_none"));
        else if (apng.mousePressed(mc, mx, my)) tooltip = GuiText.tr(KEY + "format_apng");
        else if (gif.mousePressed(mc, mx, my)) tooltip = GuiText.tr(KEY + "format_gif");
        else if (mx >= x && mx < x + inner && my >= y + 138 && my < y + 148) tooltip = statusLine();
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
        StandaloneManagerPreview.drawCreator(
            skin,
            showCape ? previewTexture.getLocation() : null,
            model,
            x + PREVIEW,
            y,
            inner - PREVIEW,
            132,
            mx,
            my);
    }

    /** Makes the preview again; while one is being made, the next waits for it, so dragging stays smooth. */
    private void requestPreview() {
        if (closed) return;
        if (previewRunning) {
            previewDirty = true;
            return;
        }
        previewRunning = true;
        previewDirty = false;
        CapeCreator.Snapshot snapshot = creator.snapshot();
        runInBackground(() -> {
            CapeCreator.PreviewFrames frames = snapshot.preview();
            onClientThread(() -> {
                previewRunning = false;
                if (closed) return;
                if (previewDirty) requestPreview();
                else previewTexture.show(frames);
            });
        }, () -> previewRunning = false);
    }

    private void colorPicked(int rgb) {
        if ((rgb & 0xFFFFFF) == creator.getColor()) return;
        creator.setColor(rgb);
        requestPreview();
    }

    // -- Files --

    private void chooseImage() {
        pick(true, file -> {
            CapeSource source = CapeCreator.loadImage(file);
            onClientThread(() -> {
                creator.setImage(source, file.getName());
                status = source.animated()
                    ? GuiText.tr("wawelauth.gui.cape_creator.loaded_animated", source.frameCount())
                    : GuiText.tr("wawelauth.gui.cape_creator.loaded_still");
                requestPreview();
            });
        });
    }

    private void chooseBackground() {
        pick(false, file -> {
            java.awt.image.BufferedImage background = CapeCreator.loadBackground(file);
            onClientThread(() -> {
                creator.setBackground(background, file.getName());
                requestPreview();
            });
        });
    }

    private interface FileTask {

        void run(File file) throws IOException;
    }

    private void pick(boolean artwork, FileTask task) {
        String title = GuiText.tr(KEY + (artwork ? "pick_image" : "pick_background"));
        File directory = lastDirectory;
        TextureFileDialogs.show(this, () -> TextureFileDialogs.pickArtwork(title, directory, !artwork), file -> {
            lastDirectory = file.getParentFile();
            busy = true;
            runInBackground(() -> {
                try {
                    task.run(file);
                    onClientThread(() -> busy = false);
                } catch (IOException | RuntimeException e) {
                    onClientThread(() -> {
                        busy = false;
                        status = GuiText.tr(KEY + "load_failed", file.getName(), message(e));
                    });
                }
            }, () -> busy = false);
        }, error -> status = error);
    }

    private void save() {
        CapeCreator.Snapshot snapshot = creator.snapshot();
        CapeExport.Format format = saveFormat;
        String extension = creator.isAnimated() && format == CapeExport.Format.GIF ? "gif" : "png";
        String title = GuiText.tr(KEY + "save_title");
        String suggested = baseName(creator.getImageName()) + "-cape." + extension;
        File directory = lastDirectory;
        TextureFileDialogs
            .show(this, () -> TextureFileDialogs.pickSaveFile(title, directory, suggested, extension), file -> {
                lastDirectory = file.getParentFile();
                busy = true;
                runInBackground(() -> {
                    try {
                        CapeExport export = snapshot.export(this::reportProgress, format);
                        StandaloneManagerTexture.saveNew(file, export.getData());
                        onClientThread(() -> {
                            busy = false;
                            status = GuiText.tr(KEY + "saved", file.getAbsolutePath(), size(export));
                        });
                    } catch (IOException | RuntimeException e) {
                        onClientThread(() -> {
                            busy = false;
                            status = GuiText.tr(KEY + "save_failed", message(e));
                        });
                    }
                }, () -> busy = false);
            }, error -> status = error);
    }

    // -- Upload --

    private void probeUpload() {
        WawelClient client = WawelClient.instance();
        if (account == null || client == null) return;
        client.getAccountManager()
            .probeCapeUpload(account.getId())
            .thenAccept(info -> onClientThread(() -> uploadInfo = info));
    }

    private boolean canExport() {
        return creator.hasImage() && !busy;
    }

    /** What keeps the cape from this server, or null when it fits. Checked again after the file is made. */
    private String limitProblem(CapeUploadInfo info, int width, int height, int frames, boolean animated, int bytes) {
        if (info.isOffline()) return null;
        if (width > info.getMaxCapeWidth() || height > info.getMaxCapeHeight()) {
            return GuiText.tr("wawelauth.gui.cape_creator.too_big", info.getMaxCapeWidth(), info.getMaxCapeHeight());
        }
        if (animated && !info.allowsAnimatedCapes()) {
            return GuiText.tr("wawelauth.gui.cape_creator.no_animated");
        }
        if (animated && frames > info.getMaxFrames()) {
            return GuiText.tr("wawelauth.gui.cape_creator.too_many_frames", info.getMaxFrames());
        }
        int maxBytes = animated ? info.getMaxAnimatedBytes() : info.getMaxFileSizeBytes();
        if (bytes > maxBytes) {
            return GuiText.tr("wawelauth.gui.cape_creator.file_too_big", megabytes(bytes), megabytes(maxBytes));
        }
        return null;
    }

    /** The last thing that happened, or else why this account gets no Upload button. */
    private String statusLine() {
        if (status != null && !status.isEmpty()) return status;
        CapeUploadInfo info = uploadInfo;
        return info != null && !info.isAllowed() && info.getReason() != null ? GuiText.tr(info.getReason()) : "";
    }

    private void upload() {
        CapeUploadInfo info = uploadInfo;
        WawelClient client = WawelClient.instance();
        if (info == null || !info.isAllowed() || account == null || client == null) return;
        String problem = limitProblem(
            info,
            CapeCreator.width(creator.getScale()),
            CapeCreator.height(creator.getScale()),
            creator.getFrameCount(),
            creator.isAnimated(),
            0);
        if (problem != null) {
            status = problem;
            return;
        }
        CapeCreator.Snapshot snapshot = creator.snapshot();
        long accountId = account.getId();
        UUID profileId = account.getProfileUuid();
        busy = true;
        runInBackground(() -> {
            CapeExport export = snapshot
                .export(this::reportProgress, info.takesApng() ? CapeExport.Format.APNG : CapeExport.Format.GIF);
            String afterExport = limitProblem(
                info,
                export.getWidth(),
                export.getHeight(),
                export.getFrameCount(),
                export.isAnimated(),
                export.getData().length);
            if (afterExport != null) {
                onClientThread(() -> {
                    busy = false;
                    status = afterExport;
                });
                return;
            }
            File file = writeCape(client, info, profileId, export);
            onClientThread(() -> status = GuiText.tr(KEY + "uploading"));
            CompletableFuture<String> upload;
            try {
                upload = client.getAccountManager()
                    .uploadTexture(accountId, TextureType.CAPE, file, false);
            } catch (RuntimeException | LinkageError e) {
                if (!info.isOffline()) file.delete();
                throw e;
            }
            upload.whenComplete((result, error) -> {
                if (!info.isOffline()) file.delete();
                else if (error == null) {
                    // Only retire the previous format once the account points at its new file.
                    String alternate = export.extension()
                        .equals("gif") ? ".png" : ".gif";
                    new File(file.getParentFile(), baseName(file.getName()) + alternate).delete();
                }
                onClientThread(() -> {
                    busy = false;
                    if (error != null) {
                        Throwable cause = error.getCause() != null ? error.getCause() : error;
                        status = GuiText.tr("wawelauth.gui.cape_creator.upload_failed", message(cause));
                        return;
                    }
                    status = GuiText.tr(
                        info.isOffline() ? "wawelauth.gui.cape_creator.set_done"
                            : "wawelauth.gui.cape_creator.upload_done");
                    client.getTextureResolver()
                        .invalidate(profileId);
                    if (!info.isOffline()) AnimatedCapeTracker.remove(profileId);
                });
            });
        }, () -> busy = false);
    }

    /** Stage a complete file before replacing an offline account's current cape. */
    private static File writeCape(WawelClient client, CapeUploadInfo info, UUID profileId, CapeExport export)
        throws IOException {
        File directory = info.isOffline() ? new File(client.getDataDir(), "offline-capes") : null;
        if (directory != null) Files.createDirectories(directory.toPath());
        String suffix = "." + export.extension();
        File staged = File.createTempFile("wawelauth-cape-", suffix, directory);
        try {
            Files.write(staged.toPath(), export.getData());
            if (!info.isOffline()) return staged;
            File target = new File(directory, (profileId == null ? "cape" : profileId.toString()) + suffix);
            Files.move(staged.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return target;
        } catch (IOException | RuntimeException e) {
            staged.delete();
            throw e;
        }
    }

    // -- Threads --

    private interface Work {

        void run() throws Exception;
    }

    private void runInBackground(Work work, Runnable onFailure) {
        try {
            CompletableFuture.runAsync(() -> {
                try {
                    work.run();
                } catch (Exception | LinkageError e) {
                    WawelAuth.LOG.warn("Cape creator failed: {}", e.toString());
                    onClientThread(() -> {
                        onFailure.run();
                        status = GuiText.tr("wawelauth.gui.cape_creator.failed", message(e));
                    });
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            onFailure.run();
        }
    }

    private void reportProgress(int done, int total) {
        if (total > 1) {
            onClientThread(() -> status = GuiText.tr("wawelauth.gui.cape_creator.writing", done, total));
        }
    }

    private static void onClientThread(Runnable action) {
        Minecraft.getMinecraft()
            .func_152344_a(action); // Minecraft.addScheduledTask
    }

    private static String message(Throwable e) {
        return e.getMessage() != null ? e.getMessage()
            : e.getClass()
                .getSimpleName();
    }

    private static String baseName(String name) {
        if (name == null || name.isEmpty()) return "cape";
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String size(CapeExport export) {
        return export.getWidth() + "x" + export.getHeight() + ", " + megabytes(export.getData().length);
    }

    private static String megabytes(int bytes) {
        return String.format(Locale.ROOT, "%.2f MB", bytes / 1048576.0);
    }
}
