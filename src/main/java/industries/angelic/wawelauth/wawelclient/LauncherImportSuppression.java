package industries.angelic.wawelauth.wawelclient;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import industries.angelic.wawelauth.wawelcore.config.JsonConfigIO;

/** Keep the original on-disk format, scoped to the selected account store. */
final class LauncherImportSuppression {

    private static final String FILE_NAME = "launcher_import_suppression.json";

    private LauncherImportSuppression() {}

    static synchronized boolean isSuppressed(File directory, String providerName, UUID profileUuid) {
        File file = new File(directory, FILE_NAME);
        return file.isFile() && load(file).suppressed.contains(key(providerName, profileUuid));
    }

    static synchronized void suppress(File directory, String providerName, UUID profileUuid) {
        File file = new File(directory, FILE_NAME);
        SuppressionConfig current = load(file);
        String key = key(providerName, profileUuid);
        if (!current.suppressed.contains(key)) {
            current.suppressed.add(key);
            JsonConfigIO.save(file, current);
        }
    }

    private static String key(String providerName, UUID profileUuid) {
        return providerName + "|" + profileUuid;
    }

    private static SuppressionConfig load(File file) {
        SuppressionConfig config = JsonConfigIO.load(file, SuppressionConfig.class);
        if (config.suppressed == null) config.suppressed = new ArrayList<>();
        return config;
    }

    public static final class SuppressionConfig {

        public List<String> suppressed = new ArrayList<>();
    }
}
