package industries.angelic.wawelauth.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Shared with the offline scanner and game replays. No loader or target classes during early selection. */
public final class PatchCatalog {

    private static final Map<String, PatchCatalog> GROUPS = new HashMap<>();
    private static final Map<String, String> BUILDS = new HashMap<>();
    private static final Map<String, String> DIGESTS = new HashMap<>();

    final String mod;
    final String family;
    final String selector;
    private final Set<String> versions = new HashSet<>();
    private final Set<String> hashes = new HashSet<>();

    private PatchCatalog(String[] fields) {
        family = fields[1];
        selector = fields[2];
        mod = fields[3];
    }

    static {
        InputStream stream = PatchCatalog.class.getResourceAsStream("/wawelauth-compat.txt");
        if (stream == null) throw new IllegalStateException("Missing WA compatibility catalog");
        try (BufferedReader input = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            PatchCatalog group = null;
            String line;
            while ((line = input.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                // The final release field is the literal FML version, which can contain spaces.
                String[] fields = line.split("\\s+", line.startsWith("+") ? 4 : 0);
                switch (fields[0]) {
                    case "@":
                        if (fields.length != 4 || !fields[3].matches("-|[0-9a-f]{64}")
                            || BUILDS.put(fields[1], fields[2]) != null)
                            throw new IOException("Invalid platform " + line);
                        if (!"-".equals(fields[3])) DIGESTS.put(fields[1], fields[3]);
                        group = null;
                        break;
                    case "+":
                        if (group == null || (fields.length != 3 && fields.length != 4))
                            throw new IOException("Invalid release " + line);
                        group.versions.add(fields.length == 4 ? fields[3] : fields[1]);
                        if (!"-".equals(fields[2])
                            && (!fields[2].matches("[0-9a-f]{64}") || !group.hashes.add(fields[2])))
                            throw new IOException("Invalid hash " + line);
                        break;
                    default:
                        if (fields.length != 6 || !fields[2].matches("native|review|annotation|both|digest|container"))
                            throw new IOException("Invalid group " + line);
                        group = new PatchCatalog(fields);
                        if (GROUPS.put(fields[0], group) != null) throw new IOException("Duplicate group " + line);
                }
            }
            for (PatchCatalog spec : GROUPS.values()) {
                if (spec.requiresHash() && spec.hashes.isEmpty())
                    throw new IOException("Missing digest for " + spec.mod);
                if (!spec.selector.matches("native|review") && (spec.mod.equals("-") || spec.versions.isEmpty()))
                    throw new IOException("Missing release selector for " + spec.mod);
            }
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    static PatchCatalog group(String name) {
        PatchCatalog group = GROUPS.get(name);
        if (group == null || group.selector.equals("review")) throw new IllegalStateException("Missing patch " + name);
        return group;
    }

    static String build(String platform) {
        String build = BUILDS.get(platform);
        if (build == null) throw new IllegalStateException("Missing platform " + platform);
        return build;
    }

    static String digest(String platform) {
        String digest = DIGESTS.get(platform);
        if (digest == null || !digest.matches("[0-9a-f]{64}"))
            throw new IllegalStateException("Missing pin " + platform);
        return digest;
    }

    public static boolean acceptsVersion(String group, String version) {
        return group(group).acceptsVersion(version);
    }

    boolean acceptsVersion(String version) {
        return versions.contains(version);
    }

    boolean acceptsHash(String digest) {
        return hashes.contains(digest);
    }

    boolean requiresHash() {
        return selector.equals("digest") || selector.equals("both");
    }
}
