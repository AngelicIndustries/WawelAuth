package industries.angelic.wawelauth.wawelclient;

import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.wawelclient.data.ClientProvider;

public class ConnectionProviderCacheTest {

    private static final String UPPER = "https://example.invalid/North";
    private static final String LOWER = "https://example.invalid/north";

    @Test
    public void newAnnouncementDropsOldPlayerMappingsAndNameLookup() {
        ConnectionProviderCache cache = new ConnectionProviderCache();
        ClientProvider old = new ClientProvider();
        old.setApiRoot(UPPER);
        UUID player = UUID.randomUUID();
        cache.setProviders(Collections.singletonList(old));
        cache.setServerNameLookup(true);
        cache.associatePlayer(player, old);

        ClientProvider next = new ClientProvider();
        next.setApiRoot(LOWER);
        cache.setProviders(Collections.singletonList(next));
        Assert.assertNull(cache.getPlayerProvider(player));
        Assert.assertFalse(cache.hasServerNameLookup());
        Assert.assertSame(next, cache.getDefaultProvider());
        Assert.assertNull(cache.findBySessionServerUrl(UPPER + "/sessionserver"));

        cache.associatePlayer(player, next);
        cache.clear();
        Assert.assertFalse(cache.isActive());
        Assert.assertNull(cache.getPlayerProvider(player));
    }

    @Test
    public void matchesThePathInEitherProviderOrder() {
        ClientProvider upper = new ClientProvider();
        upper.setSessionServerUrl(UPPER + "/sessionserver");
        ClientProvider lower = new ClientProvider();
        lower.setApiRoot(LOWER);
        ConnectionProviderCache cache = new ConnectionProviderCache();
        for (boolean reverse : new boolean[] { true, false }) {
            cache.setProviders(reverse ? Arrays.asList(lower, upper) : Arrays.asList(upper, lower));
            Assert.assertSame(upper, cache.findBySessionServerUrl("HTTPS://EXAMPLE.INVALID/North/sessionserver/"));
            Assert.assertSame(lower, cache.findBySessionServerUrl(LOWER + "/sessionserver"));
        }
    }

    @Test
    public void otherPathAloneDoesNotMatch() {
        ClientProvider lower = new ClientProvider();
        lower.setSessionServerUrl(LOWER + "/sessionserver");
        ConnectionProviderCache cache = new ConnectionProviderCache();
        cache.setProviders(Collections.singletonList(lower));
        Assert.assertNull(cache.findBySessionServerUrl(UPPER + "/sessionserver"));
    }

    @Test
    public void derivesSessionEndpointAfterTrimmingRootSlashes() {
        ClientProvider upper = new ClientProvider();
        upper.setApiRoot(UPPER + "/");
        ConnectionProviderCache cache = new ConnectionProviderCache();
        cache.setProviders(Collections.singletonList(upper));
        Assert.assertSame(upper, cache.findBySessionServerUrl(UPPER + "/sessionserver"));
        Assert.assertNull(cache.findBySessionServerUrl("http://example.invalid/North/sessionserver"));
        Assert.assertNull(cache.findBySessionServerUrl("https://example.invalid:8443/North/sessionserver"));
    }
}
