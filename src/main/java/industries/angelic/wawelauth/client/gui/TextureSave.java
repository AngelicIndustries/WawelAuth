package industries.angelic.wawelauth.client.gui;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import industries.angelic.wawelauth.wawelclient.platform.ClientPlatform;
import industries.angelic.wawelauth.wawelcore.data.TextureType;
import industries.angelic.wawelauth.wawelcore.image.GifUtil;

public final class TextureSave {

    private static final String KEY = ManagerPanel.MANAGER;
    private boolean busy;

    public interface Source {

        byte[] read() throws IOException;
    }

    public static String suggestedName(String profile, TextureType type, byte[] data) {
        String name = profile == null || profile.isEmpty() ? "player" : profile.replaceAll("[^A-Za-z0-9_-]", "_");
        return name + (type == TextureType.SKIN ? "-skin." : "-cape.") + (GifUtil.isGif(data) ? "gif" : "png");
    }

    public static void saveNew(File file, byte[] data) throws IOException {
        Files.write(file.toPath(), data, StandardOpenOption.CREATE_NEW);
    }

    public void saveAs(java.util.concurrent.Executor ui, Source source, String name, TextureType type,
        BooleanSupplier current, File directory, Consumer<String> status) {
        if (busy) return;
        busy = true;
        CompletableFuture.supplyAsync(() -> {
            try {
                return source.read();
            } catch (IOException e) {
                throw new CompletionException(e);
            }
        })
            .whenComplete((bytes, error) -> ui.execute(() -> {
                busy = false;
                if (!current.getAsBoolean()) return;
                if (error != null) {
                    status.accept(ClientPlatform.tr(KEY + "texture_save_failed", error.getMessage()));
                    return;
                }
                String suggested = suggestedName(name, type, bytes);
                String extension = suggested.substring(suggested.lastIndexOf('.') + 1);
                String title = ClientPlatform
                    .tr(KEY + (type == TextureType.SKIN ? "save_skin_title" : "save_cape_title"));
                TextureFileDialogs.show(
                    ui,
                    current,
                    () -> TextureFileDialogs.pickSaveFile(title, directory, suggested, extension),
                    destination -> {
                        if (!current.getAsBoolean()) return;
                        busy = true;
                        CompletableFuture.runAsync(() -> {
                            try {
                                saveNew(destination, bytes);
                            } catch (IOException e) {
                                throw new CompletionException(e);
                            }
                        })
                            .whenComplete((ignored, failure) -> ui.execute(() -> {
                                busy = false;
                                if (current.getAsBoolean()) status.accept(
                                    failure == null
                                        ? ClientPlatform.tr(KEY + "texture_saved", destination.getAbsolutePath())
                                        : failure.getCause() instanceof java.nio.file.FileAlreadyExistsException
                                            ? ClientPlatform.tr(KEY + "file_exists")
                                            : ClientPlatform.tr(KEY + "texture_save_failed", failure.getMessage()));
                            }));
                    },
                    status);
            }));
    }
}
