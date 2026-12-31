package industries.angelic.wawelauth.client.gui;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import industries.angelic.wawelauth.wawelclient.platform.ClientPlatform;

/**
 * Shared by the account manager and cape creator. Adapted from AngelLib FileUtil (2157406, LGPL-3.0, 2026-12-30).
 */
public final class TextureFileDialogs {

    interface Backend {

        /** Blocking. A null saveName means Open, a null return means Cancel. */
        File choose(String title, File directory, String saveName, String[] extensions) throws Exception;
    }

    static Backend backend = new DesktopFilePicker();
    private static boolean showing;

    private TextureFileDialogs() {}

    public static final class FilePickerResult {

        public enum Status {
            SELECTED,
            CANCELLED,
            UNAVAILABLE,
            ERROR
        }

        private final Status status;
        private final File file;
        private final String message;

        private FilePickerResult(Status status, File file, String message) {
            this.status = status;
            this.file = file;
            this.message = message;
        }

        public static FilePickerResult selected(File file) {
            return new FilePickerResult(Status.SELECTED, file, null);
        }

        public static FilePickerResult cancelled() {
            return new FilePickerResult(Status.CANCELLED, null, null);
        }

        public static FilePickerResult unavailable(String message) {
            return new FilePickerResult(Status.UNAVAILABLE, null, message);
        }

        public static FilePickerResult error(String message) {
            return new FilePickerResult(Status.ERROR, null, message);
        }

        public Status getStatus() {
            return status;
        }

        public File getFile() {
            return file;
        }

        public String getMessage() {
            return message;
        }
    }

    static File getDefaultFileSelectionDirectory() {
        String userHome = System.getProperty("user.home", "");
        if (userHome != null && !userHome.trim()
            .isEmpty()) {
            File home = new File(userHome);
            if (home.isDirectory()) {
                return home;
            }
        }
        return new File(".");
    }

    public static FilePickerResult pickTexture(String title, File directory, boolean skin) {
        return skin ? pickFile(title, directory, "png") : pickFile(title, directory, "png", "gif");
    }

    public static FilePickerResult pickArtwork(String title, File directory, boolean background) {
        return background ? pickFile(title, directory, "png") : pickFile(title, directory, "gif", "png", "jpg", "jpeg");
    }

    private static FilePickerResult pickFile(String title, File directory, String... extensions) {
        return choose(title, directory, null, extensions);
    }

    public static FilePickerResult pickSaveFile(String title, File directory, String name, String extension) {
        return choose(title, directory, name, new String[] { extension });
    }

    private static FilePickerResult choose(String title, File directory, String saveName, String[] extensions) {
        try {
            File file = backend.choose(
                title,
                directory == null ? getDefaultFileSelectionDirectory() : directory,
                saveName,
                extensions);
            if (file == null) return FilePickerResult.cancelled();
            if (saveName == null) {
                if (!file.isFile())
                    return FilePickerResult.error(ClientPlatform.tr("wawelauth.gui.file_picker.not_a_file"));
                if (!file.canRead())
                    return FilePickerResult.error(ClientPlatform.tr("wawelauth.gui.file_picker.not_readable"));
            }
            String lower = file.getName()
                .toLowerCase(Locale.ROOT);
            for (String ext : extensions) {
                if (lower.endsWith("." + ext)) return FilePickerResult.selected(file);
            }
            if (saveName != null)
                return FilePickerResult.selected(new File(file.getParentFile(), file.getName() + "." + extensions[0]));
            return FilePickerResult.error(
                ClientPlatform.tr("wawelauth.gui.file_picker.unsupported_type", "." + String.join(", .", extensions)));
        } catch (UnsupportedOperationException e) {
            return FilePickerResult.unavailable(ClientPlatform.tr("wawelauth.gui.file_picker.unavailable"));
        } catch (InterruptedException e) {
            Thread.currentThread()
                .interrupt();
            return FilePickerResult.error(ClientPlatform.tr("wawelauth.gui.file_picker.interrupted"));
        } catch (Exception | LinkageError e) {
            String detail = e.getMessage() == null ? e.getClass()
                .getSimpleName() : e.getMessage();
            return FilePickerResult.error(ClientPlatform.tr("wawelauth.gui.common.failed_message", detail));
        }
    }

    /** Standalone screens stay in place during the native dialog. Only the owning screen can use the result. */
    public static void show(Executor ui, BooleanSupplier active, Supplier<FilePickerResult> dialog,
        Consumer<File> selected, Consumer<String> error) {
        if (showing) return;
        showing = true;
        Thread picker = new Thread(() -> {
            FilePickerResult result = dialog.get();
            ui.execute(() -> {
                showing = false;
                if (!active.getAsBoolean()) return;
                if (result.status == FilePickerResult.Status.SELECTED) selected.accept(result.file);
                else if (result.status != FilePickerResult.Status.CANCELLED) error.accept(result.message);
            });
        }, "WawelAuth-FilePicker");
        picker.setDaemon(true);
        picker.start();
    }
}
