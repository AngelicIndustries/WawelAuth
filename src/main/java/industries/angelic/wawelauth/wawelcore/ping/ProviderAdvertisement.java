package industries.angelic.wawelauth.wawelcore.ping;

import java.util.List;

import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.config.RegistrationPolicy;

/** Public provider settings needed for server list and post-join announcements. */
public interface ProviderAdvertisement {

    boolean isLocalAuthEnabled();

    String getEffectiveApiRoot();

    List<String> getSkinDomains();

    RegistrationPolicy getRegistrationPolicy();

    List<FallbackServer> getFallbackServers();
}
