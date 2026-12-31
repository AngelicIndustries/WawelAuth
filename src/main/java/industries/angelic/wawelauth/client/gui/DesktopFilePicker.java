package industries.angelic.wawelauth.client.gui;

import java.awt.Desktop;
import java.awt.FileDialog;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Desktop parts adapted from AngelLib FileUtil (2157406, LGPL-3.0, 2026-12-30).
 * Open and Save share dispatch, native buffer lifetime and cancellation handling.
 */
public final class DesktopFilePicker implements TextureFileDialogs.Backend {

    static boolean isAndroidLauncher() {
        try {
            Class<?> bridge = Class
                .forName("org.lwjgl.glfw.CallbackBridge", false, DesktopFilePicker.class.getClassLoader());
            bridge.getMethod("nativeClipboard", int.class, byte[].class);
            return true;
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return false;
        }
    }

    public static void openFolder(File directory) {
        if (directory == null || (!directory.isDirectory() && !directory.mkdirs())) return;
        String url = directory.toURI()
            .toASCIIString();
        try {
            if (isAndroidLauncher()) {
                // Pojav's open action accepts a NUL-terminated UTF-8 URI.
                Class.forName("org.lwjgl.glfw.CallbackBridge")
                    .getMethod("nativeClipboard", int.class, byte[].class)
                    .invoke(null, 2002, (url + "\0").getBytes(StandardCharsets.UTF_8));
                return;
            }
            if (Desktop.isDesktopSupported() && Desktop.getDesktop()
                .isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop()
                    .open(directory);
                return;
            }
        } catch (ReflectiveOperationException | IOException | RuntimeException | LinkageError ignored) {
            // Older desktop and launcher implementations may only support opening a file URI.
        }
        for (String type : new String[] { "org.lwjglx.Sys", "org.lwjgl.Sys" }) {
            try {
                Object result = Class.forName(type)
                    .getMethod("openURL", String.class)
                    .invoke(null, url);
                if (!Boolean.FALSE.equals(result)) return;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
        }
        industries.angelic.wawelauth.wawelclient.platform.ClientPlatform
            .debug("Could not open the configuration directory");
    }

    @Override
    public File choose(String title, File directory, String saveName, String[] extensions) throws Exception {
        if (isAndroidLauncher()) throw new UnsupportedOperationException();
        String os = System.getProperty("os.name", "")
            .toLowerCase(Locale.ROOT);
        if (os.contains("mac") && new File("/usr/bin/osascript").canExecute())
            return mac(title, directory, saveName, extensions);
        if (!os.startsWith("windows")) {
            try {
                return tinyfd(title, directory, saveName, extensions);
            } catch (ReflectiveOperationException | LinkageError ignored) {
                // LWJGL 2 and some LWJGL 3 distributions lack TinyFD.
            }
        }
        if (GraphicsEnvironment.isHeadless()) throw new UnsupportedOperationException();
        return awt(title, directory, saveName, extensions);
    }

    private static File awt(String title, File directory, String saveName, String[] extensions) {
        FileDialog dialog = new FileDialog((Frame) null, title, saveName == null ? FileDialog.LOAD : FileDialog.SAVE);
        try {
            dialog.setDirectory(directory.getAbsolutePath());
            dialog.setFile(saveName == null ? "*." + String.join(";*.", extensions) : saveName);
            dialog.setVisible(true);
            String name = dialog.getFile();
            return name == null || name.isEmpty() ? null : new File(dialog.getDirectory(), name);
        } finally {
            dialog.dispose();
        }
    }

    // Resolve LWJGL 3 only when present. Keep the filter strings alive until TinyFD returns.
    private static File tinyfd(String title, File directory, String saveName, String[] extensions) throws Exception {
        Class<?> dialogs = Class.forName("org.lwjgl.util.tinyfd.TinyFileDialogs");
        Class<?> pointers = Class.forName("org.lwjgl.PointerBuffer");
        Class<?> stackType = Class.forName("org.lwjgl.system.MemoryStack");
        try (AutoCloseable stack = (AutoCloseable) stackType.getMethod("stackPush")
            .invoke(null)) {
            Object filters = stackType.getMethod("mallocPointer", int.class)
                .invoke(stack, extensions.length);
            for (String ext : extensions) {
                Object pattern = stackType.getMethod("UTF8", CharSequence.class)
                    .invoke(stack, "*." + ext);
                pointers.getMethod("put", ByteBuffer.class)
                    .invoke(filters, pattern);
            }
            pointers.getMethod("flip")
                .invoke(filters);
            String label = "(*." + String.join(", *.", extensions) + ")";
            Class<?> text = CharSequence.class;
            String path = saveName == null
                ? (String) dialogs.getMethod("tinyfd_openFileDialog", text, text, pointers, text, boolean.class)
                    .invoke(null, title, directory.getAbsolutePath() + File.separator, filters, label, false)
                : (String) dialogs.getMethod("tinyfd_saveFileDialog", text, text, pointers, text)
                    .invoke(null, title, new File(directory, saveName).getAbsolutePath(), filters, label);
            return path == null || path.isEmpty() ? null : new File(path);
        }
    }

    private static File mac(String title, File directory, String saveName, String[] extensions)
        throws IOException, InterruptedException {
        // Pass paths, titles and filters as arguments, including quotes and non-ASCII characters.
        String command = saveName == null
            ? "choose file of type (items 3 thru -1 of argv) with prompt (item 1 of argv) default location folderPath"
            : "choose file name with prompt (item 1 of argv) default name (item 3 of argv) default location folderPath";
        String script = "on run argv\nset folderPath to POSIX file (item 2 of argv)\ntry\nset picked to " + command
            + "\nreturn POSIX path of picked\non error number -128\nreturn \"\"\nend try\nend run";
        ProcessBuilder builder = new ProcessBuilder("/usr/bin/osascript", "-", title, directory.getAbsolutePath());
        if (saveName == null) java.util.Collections.addAll(builder.command(), extensions);
        else builder.command()
            .add(saveName);
        Process process = builder.redirectErrorStream(true)
            .start();
        try {
            try (java.io.OutputStream input = process.getOutputStream()) {
                input.write(script.getBytes(StandardCharsets.UTF_8));
            }
            try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String path = reader.lines()
                    .collect(java.util.stream.Collectors.joining("\n"));
                if (process.waitFor() != 0) throw new IOException(path);
                return path.isEmpty() ? null : new File(path);
            }
        } finally {
            process.destroy();
        }
    }
}
