package industries.angelic.wawelauth.client.picker;

import java.util.Locale;
import java.util.function.Function;

/** An optional login step for one saved server. It carries no game account or approval state. */
public final class ServerLoginBinding {

    /** Automatic is represented by an absent binding. Legacy reminders suppress automatic prompts. */
    public enum Assistance {

        AUTO("auto"),
        OFF("off"),
        AUTHME("authme"),
        LIMBOAUTH("limboauth");

        public final String id;

        Assistance(String id) {
            this.id = id;
        }

        public Assistance next() {
            return values()[(ordinal() + 1) % values().length];
        }

        public ServerLoginBinding bind(String address) {
            String target = normalize(address);
            if (this == AUTO || target.isEmpty()) return null;
            return new ServerLoginBinding("assistance", target, id, null);
        }

        public static Assistance current(ServerLoginBinding binding, String address) {
            if (binding == null || !binding.matches(address)) return AUTO;
            return "assistance".equals(binding.integration) ? fromHint(binding.hint) : OFF;
        }

        public static Assistance fromHint(String hint) {
            if (AUTHME.id.equals(hint)) return AUTHME;
            if (LIMBOAUTH.id.equals(hint)) return LIMBOAUTH;
            return OFF;
        }
    }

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
    static String normalize(String address) {
        return address == null ? ""
            : address.trim()
                .toLowerCase(Locale.ROOT);
    }
}
