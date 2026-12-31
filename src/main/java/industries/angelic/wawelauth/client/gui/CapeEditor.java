package industries.angelic.wawelauth.client.gui;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import industries.angelic.wawelauth.client.capecreator.CapeCreator;
import industries.angelic.wawelauth.client.capecreator.CapeExport;
import industries.angelic.wawelauth.client.capecreator.CapeSource;
import industries.angelic.wawelauth.wawelclient.AccountManager;
import industries.angelic.wawelauth.wawelclient.CapeUploadInfo;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.platform.ClientPlatform;
import industries.angelic.wawelauth.wawelcore.data.TextureType;

/** Editor state and asynchronous preview, file and upload operations for both game screens. */
public final class CapeEditor {

    public static final String KEY = "wawelauth.gui.cape_creator.";
    public static final int CLOSE = 0, IMAGE = 1, BACKGROUND = 2, COLOR = 3, CLEAR = 4, ELYTRA = 5, APNG = 6, GIF = 7,
        SAVE = 8, APPLY = 9, PREVIEW_MODE = 10;
    public static final int HEIGHT = 212, PAD = 9, STEP = 23, PREVIEW = 218;

    private final AccountManager manager;
    private final ClientAccount account;
    private final File dataDir;
    private final Executor ui;
    private final BooleanSupplier active, current;
    private final Consumer<CapeCreator.PreviewFrames> preview;
    private final Runnable invalidate;
    public final CapeCreator creator = new CapeCreator();
    public CapeUploadInfo uploadInfo;
    public CapeExport.Format saveFormat = CapeExport.Format.APNG;
    private File lastDirectory;
    private String status = "";
    public boolean busy, closed;
    private boolean previewRunning, previewDirty;

    public CapeEditor(AccountManager manager, File dataDir, ClientAccount account, Executor ui, BooleanSupplier active,
        BooleanSupplier current, Consumer<CapeCreator.PreviewFrames> preview, Runnable invalidate) {
        this.manager = manager;
        this.dataDir = dataDir;
        this.account = account;
        this.ui = ui;
        this.active = active;
        this.current = current;
        this.preview = preview;
        this.invalidate = invalidate;
    }

    public void scale(int mx) {
        float fraction = Math.max(0, Math.min(1, (mx - 64) / 88f));
        int scale = CapeCreator.MIN_SCALE + Math.round(fraction * (CapeCreator.MAX_SCALE - CapeCreator.MIN_SCALE));
        if (scale != creator.getScale()) {
            creator.setScale(scale);
            requestPreview();
        }
    }

    /** Makes the preview again; while one is being made, the next waits for it, so dragging stays smooth. */
    public void requestPreview() {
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
                else preview.accept(frames);
            });
        }, () -> previewRunning = false);
    }

    public void colorPicked(int rgb) {
        if ((rgb & 0xFFFFFF) == creator.getColor()) return;
        creator.setColor(rgb);
        requestPreview();
    }

    // -- Files --

    public void chooseImage() {
        pick(true, this::readArtwork);
    }

    public void drop(File file) {
        if (!busy && file.isFile()) load(file, this::readArtwork);
    }

    private void readArtwork(File file) throws IOException {
        CapeSource source = CapeCreator.loadImage(file);
        onClientThread(() -> {
            creator.setImage(source, file.getName());
            status = source.animated()
                ? ClientPlatform.tr("wawelauth.gui.cape_creator.loaded_animated", source.frameCount())
                : ClientPlatform.tr("wawelauth.gui.cape_creator.loaded_still");
            requestPreview();
        });
    }

    public void chooseBackground() {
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
        String title = ClientPlatform.tr(KEY + (artwork ? "pick_image" : "pick_background"));
        File directory = lastDirectory;
        TextureFileDialogs.show(
            ui,
            active,
            () -> TextureFileDialogs.pickArtwork(title, directory, !artwork),
            file -> load(file, task),
            error -> status = error);
    }

    private void load(File file, FileTask task) {
        lastDirectory = file.getParentFile();
        busy = true;
        runInBackground(() -> {
            try {
                task.run(file);
                onClientThread(() -> busy = false);
            } catch (IOException | RuntimeException e) {
                onClientThread(() -> {
                    busy = false;
                    status = ClientPlatform.tr(KEY + "load_failed", file.getName(), message(e));
                });
            }
        }, () -> busy = false);
    }

    public void save() {
        CapeCreator.Snapshot snapshot = creator.snapshot();
        CapeExport.Format format = saveFormat;
        String extension = creator.isAnimated() && format == CapeExport.Format.GIF ? "gif" : "png";
        String title = ClientPlatform.tr(KEY + "save_title");
        String suggested = baseName(creator.getImageName()) + "-cape." + extension;
        File directory = lastDirectory;
        TextureFileDialogs
            .show(ui, active, () -> TextureFileDialogs.pickSaveFile(title, directory, suggested, extension), file -> {
                lastDirectory = file.getParentFile();
                busy = true;
                runInBackground(() -> {
                    try {
                        CapeExport export = snapshot.export(this::reportProgress, format);
                        Files.write(file.toPath(), export.getData(), java.nio.file.StandardOpenOption.CREATE_NEW);
                        onClientThread(() -> {
                            busy = false;
                            status = ClientPlatform.tr(KEY + "saved", file.getAbsolutePath(), size(export));
                        });
                    } catch (IOException | RuntimeException e) {
                        onClientThread(() -> {
                            busy = false;
                            status = ClientPlatform.tr(KEY + "save_failed", message(e));
                        });
                    }
                }, () -> busy = false);
            }, error -> status = error);
    }

    // -- Upload --

    public void probeUpload() {

        if (account == null || manager == null) return;
        manager.probeCapeUpload(account.getId())
            .thenAccept(info -> onClientThread(() -> uploadInfo = info));
    }

    public boolean canExport() {
        return creator.hasImage() && !busy;
    }

    /** What keeps the cape from this server, or null when it fits. Checked again after the file is made. */
    private String limitProblem(CapeUploadInfo info, int width, int height, int frames, boolean animated, int bytes) {
        if (info.isOffline()) return null;
        if (width > info.getMaxCapeWidth() || height > info.getMaxCapeHeight()) {
            return ClientPlatform
                .tr("wawelauth.gui.cape_creator.too_big", info.getMaxCapeWidth(), info.getMaxCapeHeight());
        }
        if (animated && !info.allowsAnimatedCapes()) {
            return ClientPlatform.tr("wawelauth.gui.cape_creator.no_animated");
        }
        if (animated && frames > info.getMaxFrames()) {
            return ClientPlatform.tr("wawelauth.gui.cape_creator.too_many_frames", info.getMaxFrames());
        }
        int maxBytes = animated ? info.getMaxAnimatedBytes() : info.getMaxFileSizeBytes();
        if (bytes > maxBytes) {
            return ClientPlatform.tr("wawelauth.gui.cape_creator.file_too_big", megabytes(bytes), megabytes(maxBytes));
        }
        return null;
    }

    /** The last thing that happened, or else why this account gets no Upload button. */
    public String statusLine() {
        if (status != null && !status.isEmpty()) return status;
        CapeUploadInfo info = uploadInfo;
        return info != null && !info.isAllowed() && info.getReason() != null ? ClientPlatform.tr(info.getReason()) : "";
    }

    public void upload() {
        CapeUploadInfo info = uploadInfo;

        if (info == null || !info.isAllowed() || account == null || manager == null) return;
        if (busy || !current.getAsBoolean()) {
            status = ClientPlatform.tr(ManagerPanel.MANAGER + "change_failed");
            return;
        }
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
            if (!current.getAsBoolean())
                throw new IOException(ClientPlatform.tr(ManagerPanel.MANAGER + "change_failed"));
            File file = writeCape(dataDir, info, profileId, export);
            onClientThread(() -> status = ClientPlatform.tr(KEY + "uploading"));
            CompletableFuture<String> upload;
            try {
                upload = manager.uploadTexture(accountId, TextureType.CAPE, file, false);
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
                        status = ClientPlatform.tr("wawelauth.gui.cape_creator.upload_failed", message(cause));
                        return;
                    }
                    status = ClientPlatform.tr(
                        info.isOffline() ? "wawelauth.gui.cape_creator.set_done"
                            : "wawelauth.gui.cape_creator.upload_done");
                    invalidate.run();
                });
            });
        }, () -> busy = false);
    }

    /** Stage a complete file before replacing an offline account's current cape. */
    private static File writeCape(File dataDir, CapeUploadInfo info, UUID profileId, CapeExport export)
        throws IOException {
        File directory = info.isOffline() ? new File(dataDir, "offline-capes") : null;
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
                    ClientPlatform.debug(
                        "Cape creator failed: " + e.getClass()
                            .getSimpleName());
                    onClientThread(() -> {
                        onFailure.run();
                        status = ClientPlatform.tr("wawelauth.gui.cape_creator.failed", message(e));
                    });
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            onFailure.run();
        }
    }

    private void reportProgress(int done, int total) {
        if (total > 1) {
            onClientThread(() -> status = ClientPlatform.tr("wawelauth.gui.cape_creator.writing", done, total));
        }
    }

    private void onClientThread(Runnable action) {
        ui.execute(action);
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
