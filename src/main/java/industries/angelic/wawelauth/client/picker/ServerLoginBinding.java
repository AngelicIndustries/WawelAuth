package industries.angelic.wawelauth.client.picker;

import java.util.Locale;
import java.util.function.Function;

/** An optional login step for one saved server. It carries no game account or approval state. */
public final class ServerLoginBinding {

    /** Instructions only. A provider maps supported hints to local translation keys and rejects others with null. */
    public static final class Provider {

        private final String key;
        private final Function<String, String> reminder;

        public Provider(String key, Function<String, String> reminder) {
            this.key = key;
            this.reminder = reminder;
        }

        public ServerLoginBinding bind(String address, String hint) {
            String target = normalize(address);
            if (target.isEmpty()) return null;
            String message = reminder.apply(hint);
            return message == null ? null : new ServerLoginBinding(key, target, hint, message);
        }

        public ServerLoginBinding restore(String integration, String target, String hint) {
            return key.equals(integration) ? bind(target, hint) : null;
        }

        public boolean owns(ServerLoginBinding binding) {
            return binding != null && key.equals(binding.integration);
        }
    }

    public final String integration;
    public final String target;
    public final String hint;
    public final String reminderKey;

    private ServerLoginBinding(String integration, String target, String hint, String reminderKey) {
        this.integration = integration;
        this.target = target;
        this.hint = hint;
        this.reminderKey = reminderKey;
    }

    public boolean matches(String address) {
        return target.equals(normalize(address));
    }

    // Preserve explicit ports, brackets and trailing dots. Never resolve DNS or match a parent domain.
    private static String normalize(String address) {
        return address == null ? ""
            : address.trim()
                .toLowerCase(Locale.ROOT);
    }
}
