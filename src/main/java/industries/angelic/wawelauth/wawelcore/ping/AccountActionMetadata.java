package industries.angelic.wawelauth.wawelcore.ping;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import industries.angelic.wawelauth.wawelcore.config.RegistrationPolicy;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;

/** Shared by the local server ping and the provider's meta.wawelauth extension. */
public final class AccountActionMetadata {

    public static final String KEY = "accountActions";
    private static final int VERSION = 1;

    private AccountActionMetadata() {}

    public static JsonObject encode(RegistrationPolicy policy) {
        JsonObject actions = new JsonObject();
        actions.addProperty("version", VERSION);
        actions.addProperty("registration", (policy != null ? policy : RegistrationPolicy.CLOSED).name());
        actions.addProperty("changePassword", true);
        actions.addProperty("deleteAccount", true);
        return actions;
    }

    /** Only an absent extension permits legacy detection. Unknown or malformed actions stay unavailable. */
    public static AccountActions decode(JsonElement element, AccountActions fallback) {
        if (element == null) return fallback;
        if (!element.isJsonObject()) return AccountActions.UNSUPPORTED;
        JsonObject actions = element.getAsJsonObject();
        JsonElement version = actions.get("version");
        if (version == null || !version.isJsonPrimitive()
            || !version.getAsJsonPrimitive()
                .isNumber()
            || !Integer.toString(VERSION)
                .equals(version.getAsString()))
            return AccountActions.UNSUPPORTED;

        RegistrationPolicy policy = RegistrationPolicy.CLOSED;
        JsonElement registration = actions.get("registration");
        if (registration != null && registration.isJsonPrimitive()
            && registration.getAsJsonPrimitive()
                .isString()) {
            for (RegistrationPolicy candidate : RegistrationPolicy.values()) {
                if (candidate.name()
                    .equals(registration.getAsString())) policy = candidate;
            }
        }
        return AccountActions
            .available(policy, enabled(actions.get("changePassword")), enabled(actions.get("deleteAccount")));
    }

    private static boolean enabled(JsonElement value) {
        return value != null && value.isJsonPrimitive()
            && value.getAsJsonPrimitive()
                .isBoolean()
            && value.getAsBoolean();
    }
}
