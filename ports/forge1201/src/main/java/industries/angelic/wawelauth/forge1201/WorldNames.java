package industries.angelic.wawelauth.forge1201;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.google.gson.Gson;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames;

/** One world, one name directory. Only the server thread writes, after the vanilla admission checks. */
final class WorldNames implements ServerNames.Store {
    private static final Gson JSON = new Gson();
    private final Path file;
    private final Map<UUID, ServerNames.Entry> entries = new LinkedHashMap<>();

    WorldNames(Path file) throws IOException {
        this.file = file;
        if (Files.notExists(file)) return;
        ServerNames.Entry[] saved = JSON.fromJson(Files.readString(file), ServerNames.Entry[].class);
        if (saved == null) throw new IOException("Empty WA name directory");
        var names = new HashSet<String>();
        for (ServerNames.Entry entry : saved) {
            if (entry == null || entry.id == null || entry.issuer == null || entry.issuer.isBlank()
                || !LoginDirectory.validName(entry.name) || !LoginDirectory.validName(entry.original)
                || entries.put(entry.id, entry) != null || !names.add(entry.name.toLowerCase(Locale.ROOT))) {
                throw new IOException("Invalid or duplicate WA name directory entry");
            }
        }
    }

    boolean contains(UUID id) {
        return entries.containsKey(id);
    }

    void importReviewed(List<ServerNames.Entry> reviewed) throws IOException {
        // The review validates all rows against this directory before a single atomic replacement.
        for (var entry : reviewed) entries.put(entry.id, entry);
        try {
            write();
        } catch (IOException failure) {
            for (var entry : reviewed) entries.remove(entry.id);
            throw failure;
        }
    }

    void initialize() throws IOException {
        if (Files.notExists(file)) {
            Files.createDirectories(file.getParent());
            write();
        }
    }

    @Override
    public Iterable<ServerNames.Entry> load() {
        return entries.values();
    }

    @Override
    public void save(ServerNames.Entry entry, boolean firstAdmission) {
        ServerNames.Entry previous = entries.put(entry.id, entry);
        try {
            write();
        } catch (IOException e) {
            if (previous == null) entries.remove(entry.id);
            else entries.put(entry.id, previous);
            throw new UncheckedIOException(e);
        }
    }

    private void write() throws IOException {
        Path tmp = Files.createTempFile(file.getParent(), "wawelauth-", ".tmp");
        try {
            Files.writeString(tmp, JSON.toJson(entries.values()));
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
