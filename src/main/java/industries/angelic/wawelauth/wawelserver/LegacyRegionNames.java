package industries.angelic.wawelauth.wawelserver;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BiConsumer;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

/** Optional evidence exported by region_owners.py while the world is stopped. Never traverse Anvil at startup. */
final class LegacyRegionNames {

    private LegacyRegionNames() {}

    static void collect(File world, BiConsumer<String, String> found) throws IOException {
        Path file = world.toPath()
            .resolve("wawelauth-region-owners.json");
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return;
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > 8 * 1024 * 1024)
            throw new IOException("Invalid region owner export " + file);
        Set<String> keys = new HashSet<>();
        try (JsonReader in = new JsonReader(Files.newBufferedReader(file, StandardCharsets.UTF_8))) {
            in.beginObject();
            while (in.hasNext()) {
                String source = in.nextName();
                if (!keys.add(source)) throw new IOException("Duplicate region owner field " + source);
                if ("format".equals(source)) {
                    if (!"wa-region-owners-v1".equals(in.nextString()))
                        throw new IOException("Unknown region owner format");
                    continue;
                }
                if (!"ChickenChunks".equals(source) && !"PortalGun".equals(source))
                    throw new IOException("Unknown region owner source " + source);
                in.beginArray();
                while (in.hasNext()) {
                    if (in.peek() != JsonToken.STRING) throw new IOException("Expected owner name");
                    String name = in.nextString();
                    if (name.isEmpty() || name.length() > 16) throw new IOException("Invalid region owner name");
                    found.accept(source, name);
                }
                in.endArray();
            }
            in.endObject();
            if (keys.size() != 3 || in.peek() != JsonToken.END_DOCUMENT)
                throw new IOException("Incomplete region owner export " + file);
        }
    }
}
