package industries.angelic.wawelauth.wawelcore.ping;

import java.nio.charset.StandardCharsets;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Shared encoder/decoder for the post-join capability sync payload.
 */
public final class WawelCapabilitySyncPayload {

    public static final String CHANNEL = "WAUTH|CAPS";
    /** The server answers {@code NameLookupPacket}, which older servers would reject. */
    public static final String KEY_NAME_LOOKUP = "nameLookup";

    private WawelCapabilitySyncPayload() {}

    public static byte[] encodeServerPayload(ProviderAdvertisement config, String localPublicKeyBase64) {
        return encode(config, localPublicKeyBase64, true);
    }

    /** Only advertise lookup support when this host handles name requests. */
    public static byte[] encode(ProviderAdvertisement config, String localPublicKeyBase64, boolean nameLookup) {
        JsonObject payload = WawelPingPayload.buildServerPayload(config, localPublicKeyBase64);
        if (nameLookup) payload.addProperty(KEY_NAME_LOOKUP, true);
        return payload.toString()
            .getBytes(StandardCharsets.UTF_8);
    }

    public static JsonObject decodePayload(byte[] data) {
        if (data == null || data.length == 0) {
            return null;
        }

        try {
            JsonElement parsed = new JsonParser().parse(new String(data, StandardCharsets.UTF_8));
            return parsed != null && parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        } catch (Exception e) {
            return null;
        }
    }
}
