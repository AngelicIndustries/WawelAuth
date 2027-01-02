package industries.angelic.wawelauth.wawelserver;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;

import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.util.ProfileNameLookup;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;
import industries.angelic.wawelauth.wawelcore.util.StringUtil;

public final class ProviderLookup {

    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 10_000;

    private static final String API_LOCATION_HEADER = "X-Authlib-Injector-API-Location";
    private static final String API_LOCATION_HEADER_ALT = "X-Authlib-Injector-Api-Location";

    private ProviderLookup() {}

    static List<String> candidateUrls(FallbackServer fallback) {
        String services = StringUtil.trimToNull(fallback.getServicesUrl());
        String session = ProviderEndpoint.configuredKey(fallback.getSessionServerUrl());
        if (services == null && ProviderEndpoint.MOJANG_SESSION.equals(session)) {
            services = ProviderEndpoint.MINECRAFT_SERVICES;
        }
        return ProfileNameLookup.candidateUrls(fallback.getApiRoot(), services, fallback.getAccountUrl(), session);
    }

    public static ProfileNameLookup.Result resolve(String username, FallbackServer fallback) throws IOException {
        var result = ProfileNameLookup.lookup(username, candidateUrls(fallback), ProviderLookup::post);
        // Some bulk endpoints return extra rows. A different player is never a moderation target.
        return result != null && username.equalsIgnoreCase(result.getName()) ? result : null;
    }

    private static ProfileNameLookup.Response post(String url, byte[] payload) throws IOException {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Accept", "application/json");

            conn.setFixedLengthStreamingMode(payload.length);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(payload);
            }

            int status = conn.getResponseCode();
            String apiLocation = header(conn, API_LOCATION_HEADER, API_LOCATION_HEADER_ALT);
            String body = status == 200
                ? ProfileNameLookup.readUtf8(conn.getInputStream(), ProfileNameLookup.MAX_JSON_BYTES)
                : null;
            return new ProfileNameLookup.Response(status, body, apiLocation);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String header(HttpURLConnection conn, String first, String second) {
        String value = conn.getHeaderField(first);
        if (value != null) return value;
        return conn.getHeaderField(second);
    }

}
