package industries.angelic.wawelauth.wawelclient;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import industries.angelic.wawelauth.wawelcore.config.ClientRestrictions;
import industries.angelic.wawelauth.wawelcore.config.JsonConfigIO;
import industries.angelic.wawelauth.wawelcore.config.LocalConfig;

/** Instance preferences. A draft never changes the active account store or the running policy. */
public final class ClientSettings {

    public enum Rule {

        SKIN("disableSkinUpload"),
        CAPE("disableCapeUpload"),
        RESET("disableTextureReset"),
        CREDENTIALS("disableCredentials");

        public final String key;

        Rule(String key) {
            this.key = key;
        }

        private String[] defaults() {
            return this == CREDENTIALS ? ClientRestrictions.defaultCredentials() : new String[0];
        }

        private String[] patterns(LocalConfig config) {
            return config.patterns(key, defaults());
        }

        public String text(LocalConfig config) {
            return String.join("\n", patterns(config));
        }

        public String defaultText() {
            return String.join("\n", defaults());
        }

        public int invalidLine(LocalConfig config) {
            return invalidLine(patterns(config));
        }

        private static int invalidLine(String[] lines) {
            for (int i = 0; i < lines.length; i++) {
                if (lines[i] == null) return i + 1;
                try {
                    Pattern.compile(lines[i], Pattern.CASE_INSENSITIVE);
                } catch (PatternSyntaxException invalid) {
                    return i + 1;
                }
            }
            return 0;
        }

        // Keep the editor usable after a bad manual edit. Restrict only the affected operation.
        private String[] effective(LocalConfig config) {
            String[] lines = patterns(config);
            return invalidLine(lines) == 0 ? lines : new String[] { ".*" };
        }

        /** Returns the first invalid line, or zero after updating the draft. Empty lists are explicit. */
        public int update(LocalConfig draft, String text) {
            String[] lines = text.split("\\R");
            int invalid = invalidLine(lines);
            if (invalid != 0) return invalid;
            int count = 0;
            for (String line : lines) {
                if (!line.trim()
                    .isEmpty()) lines[count++] = line;
            }
            String[] value = Arrays.copyOf(lines, count);
            draft.setPatterns(key, Arrays.equals(value, defaults()) ? null : value);
            return 0;
        }
    }

    private final File file;
    private final boolean startedShared;
    private volatile LocalConfig current;
    private volatile ClientRestrictions restrictions;

    static LocalConfig load(File directory) {
        return JsonConfigIO.load(new File(directory, "local.json"), LocalConfig.class);
    }

    public ClientSettings(File directory) {
        file = new File(directory, "local.json");
        current = load(directory);
        startedShared = current.isUseOsConfigDir();
        restrictions = compile(current);
    }

    private static ClientRestrictions compile(LocalConfig config) {
        return new ClientRestrictions(
            Rule.SKIN.effective(config),
            Rule.CAPE.effective(config),
            Rule.RESET.effective(config),
            Rule.CREDENTIALS.effective(config));
    }

    public LocalConfig edit() {
        return JsonConfigIO.deepCopy(current, LocalConfig.class);
    }

    public ClientRestrictions restrictions() {
        return restrictions;
    }

    public boolean debug() {
        return current.isDebugMode();
    }

    public boolean needsRestart(LocalConfig draft) {
        return startedShared != draft.isUseOsConfigDir();
    }

    public void save(LocalConfig draft) throws IOException {
        LocalConfig saved = JsonConfigIO.deepCopy(draft, LocalConfig.class);
        ClientRestrictions compiled = compile(saved);
        JsonConfigIO.saveChecked(file, saved);
        current = saved;
        restrictions = compiled;
    }
}
