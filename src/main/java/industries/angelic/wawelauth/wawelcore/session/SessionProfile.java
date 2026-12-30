package industries.angelic.wawelauth.wawelcore.session;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.JsonObject;

import industries.angelic.wawelauth.wawelcore.data.ProfileProperty;
import industries.angelic.wawelauth.wawelcore.data.UuidUtil;
import industries.angelic.wawelauth.wawelcore.util.JsonUtil;

/** A session server's profile, before host-specific name assignment and packet restrictions. */
public final class SessionProfile {

    public final UUID id;
    public final String name;
    public final List<ProfileProperty> properties;

    private SessionProfile(UUID id, String name, List<ProfileProperty> properties) {
        this.id = id;
        this.name = name;
        this.properties = Collections.unmodifiableList(properties);
    }

    // The embedded service already builds a map. Avoid a JSON round trip for local joins.
    static SessionProfile local(Map<String, Object> response, String requested) {
        return response == null ? null : decode(response, response.get("properties"), requested);
    }

    static SessionProfile remote(JsonObject response, String requested) {
        return decode(response, response.get("properties"), requested);
    }

    private static SessionProfile decode(Object response, Object properties, String requested) {
        String rawId = field(response, "id");
        if (rawId == null) return null;
        UUID id;
        try {
            id = UuidUtil.fromUnsigned(rawId);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
        String name = trimmed(field(response, "name"));
        if (name == null) name = trimmed(requested);
        List<ProfileProperty> values = new ArrayList<>();
        if (properties instanceof Iterable<?>) {
            for (Object item : (Iterable<?>) properties) {
                String key = field(item, "name");
                String value = field(item, "value");
                if (key == null || value == null) continue;
                values.add(new ProfileProperty(key, value, trimmed(field(item, "signature"))));
            }
        }
        return new SessionProfile(id, name == null ? "UnknownPlayer" : name, values);
    }

    private static String field(Object source, String key) {
        if (source instanceof JsonObject) return JsonUtil.getString((JsonObject) source, key);
        if (!(source instanceof Map<?, ?>)) return null;
        Object value = ((Map<?, ?>) source).get(key);
        return value instanceof String ? (String) value : null;
    }

    static String trimmed(String value) {
        if (value == null) return null;
        String result = value.trim();
        return result.isEmpty() ? null : result;
    }
}
