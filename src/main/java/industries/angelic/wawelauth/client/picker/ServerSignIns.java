package industries.angelic.wawelauth.client.picker;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Immutable preferences for a single saved server. No passwords, codes or login state. */
public final class ServerSignIns {

    public enum Mode {

        AUTO("auto", null),
        OFF("off", ManualServerLogin.OFF),
        AUTHME("authme", null),
        SIGN_IN("sign_in", ManualServerLogin.SIGN_IN),
        REGISTER("register", ManualServerLogin.REGISTER);

        public final String id;
        private final ManualServerLogin manual;

        Mode(String id, ManualServerLogin manual) {
            this.id = id;
            this.manual = manual;
        }

        public Mode next() {
            return values()[(ordinal() + 1) % values().length];
        }

        public ServerLoginBinding reminder(String address) {
            return manual == null ? null : manual.bind(address);
        }

        public static Mode parse(String id) {
            for (Mode mode : values()) if (mode.id.equals(id)) return mode;
            return OFF;
        }
    }

    public static final ServerSignIns EMPTY = new ServerSignIns(null, Collections.emptyMap());

    private static final Pattern UUID = Pattern.compile("[a-fA-F0-9]{32}");
    private final String address;
    private final Map<String, Mode> choices;

    private ServerSignIns(String address, Map<String, Mode> entries) {
        this.address = address;
        this.choices = Collections.unmodifiableMap(entries);
    }

    // A renamed profile may belong to a different plugin account. Launcher and WA profiles never share a key.
    public static String profile(long account, String uuid, String name) {
        if (name == null || name.trim()
            .isEmpty()) return null;
        String id = uuid == null ? "" : uuid.replace("-", "");
        if (!UUID.matcher(id)
            .matches()) {
            if (account >= 0) return null;
            id = "";
        }
        return account + ":" + id.toLowerCase(java.util.Locale.ROOT) + ":" + name;
    }

    public Map<String, Mode> entries() {
        return choices;
    }

    public ServerSignIns forAddress(String target) {
        return address != null && address.equals(ServerLoginBinding.normalize(target)) ? this : EMPTY;
    }

    public Mode mode(String profile, ServerLoginBinding legacy) {
        Mode choice = choices.get(profile);
        if (choice != null) return choice;
        if (legacy == null) return Mode.AUTO;
        // Old server-wide manual reminders survive until the first profile-specific edit.
        return Mode.valueOf(
            ManualServerLogin.current(legacy, legacy.target)
                .name());
    }

    public ServerSignIns with(String target, String profile, Mode mode) {
        String normalized = ServerLoginBinding.normalize(target);
        if (normalized.isEmpty() || profile == null || profile.isEmpty()) return EMPTY;
        Map<String, Mode> copy = new LinkedHashMap<>(forAddress(normalized).entries());
        if (mode == Mode.AUTO) copy.remove(profile);
        else copy.put(profile, mode);
        return copy.isEmpty() ? EMPTY : new ServerSignIns(normalized, copy);
    }

    public ServerSignIns retainAccounts(Set<Long> accounts) {
        if (choices.isEmpty()) return this;
        Map<String, Mode> copy = new LinkedHashMap<>(choices);
        copy.keySet()
            .removeIf(key -> {
                try {
                    long id = Long.parseLong(key.substring(0, key.indexOf(':')));
                    return id != -1 && !accounts.contains(id);
                } catch (IllegalArgumentException | IndexOutOfBoundsException malformed) {
                    return true;
                }
            });
        if (copy.size() == choices.size()) return this;
        return copy.isEmpty() ? EMPTY : new ServerSignIns(address, copy);
    }
}
