package industries.angelic.wawelauth.wawelcore.ping;

import java.nio.charset.StandardCharsets;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

/** Adds provider discovery to a marked status response without modifying a host's cached status. */
public final class ProviderStatus {

    private static final int MAX_STATUS_BYTES = 32767;

    private ProviderStatus() {}

    public static String decorate(String status, JsonObject providers) {
        if (status == null || providers == null) return status;
        try {
            JsonElement parsed = new JsonParser().parse(status);
            if (!parsed.isJsonObject()) return status;
            JsonObject root = parsed.getAsJsonObject();
            JsonElement existing = root.get("angellib");
            if (existing != null && !existing.isJsonObject()) return status;
            JsonObject angel = existing == null ? new JsonObject() : existing.getAsJsonObject();
            angel.add("wawelauth", providers);
            root.add("angellib", angel);
            String json = root.toString();
            // A large favicon or player sample can leave too little room. Never truncate the issuer list.
            if (json.getBytes(StandardCharsets.UTF_8).length <= MAX_STATUS_BYTES) return json;
        } catch (JsonParseException ignored) {
            // Preserve an unexpected response from another plugin.
        }
        return status;
    }
}
