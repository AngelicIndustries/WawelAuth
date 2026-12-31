package industries.angelic.wawelauth.wawelclient;

import java.io.IOException;
import java.util.UUID;

import com.google.gson.JsonObject;

import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilHttpClient;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilRequestException;
import industries.angelic.wawelauth.wawelcore.data.UuidUtil;

/** Fetch public profile properties using the chosen provider and its configured transport. */
public final class ProviderProfiles {

    private ProviderProfiles() {}

    public static JsonObject fetch(YggdrasilHttpClient http, ClientProvider provider, UUID id, boolean signed)
        throws IOException, YggdrasilRequestException {
        String url = provider.sessionUrl("/session/minecraft/profile/" + UuidUtil.toUnsigned(id));
        return http.getJson(provider, signed ? url + "?unsigned=false" : url);
    }
}
