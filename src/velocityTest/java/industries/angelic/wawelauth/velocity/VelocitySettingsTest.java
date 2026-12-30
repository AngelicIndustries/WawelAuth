package industries.angelic.wawelauth.velocity;

import java.util.List;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.wawelcore.config.FallbackServer;

public class VelocitySettingsTest {

    private static FallbackServer provider(String url) {
        FallbackServer provider = new FallbackServer();
        provider.setSessionServerUrl(url);
        return provider;
    }

    private static VelocitySettings settings(FallbackServer... providers) {
        return new VelocitySettings("127.0.0.1", List.of(providers), false, false);
    }

    @Test
    public void enabledProvidersKeepOrderAndPathCase() {
        var first = provider("https://issuer.test/Alpha");
        var second = provider("https://issuer.test/alpha");
        var disabled = provider("https://other.test");
        disabled.setEnabled(false);
        Assert.assertEquals(List.of(first, second), settings(first, disabled, second).getFallbackServers());
        Assert.assertThrows(IllegalArgumentException.class, () -> settings(disabled));
        Assert.assertThrows(
            IllegalArgumentException.class,
            () -> settings(first, provider("https://ISSUER.test/Alpha/")));
    }

    @Test
    public void onlyLocalTestIssuersMayUseHttp() {
        settings(provider("http://127.0.0.1:8080/auth/sessionserver"));
        for (String url : List.of(
            "",
            "http://issuer.test",
            "https://user@issuer.test",
            "https://issuer.test?foo",
            "https://issuer.test/#fragment",
            "https://issuer.test:99999")) {
            Assert.assertThrows(IllegalArgumentException.class, () -> settings(provider(url)));
        }
    }

    @Test
    public void velocitySessionEndpointMustBeTheExactLoopbackListener() {
        String endpoint = "http://127.0.0.1:24000/session/minecraft/hasJoined";
        Assert.assertEquals(24000, VelocitySessions.localPort(endpoint));
        Assert.assertThrows(IllegalArgumentException.class, () -> VelocitySessions.localPort(null));
        for (String invalid : List.of(
            endpoint + "?x",
            endpoint.replace("127.0.0.1", "0.0.0.0"),
            endpoint.replace("24000", "0"),
            endpoint.replace("24000", "99999"),
            endpoint.replace("http:", "https:"))) {
            Assert.assertThrows(IllegalArgumentException.class, () -> VelocitySessions.localPort(invalid));
        }
    }

    @Test
    public void onlyUnambiguousLoginRequestsReachProviders() {
        Assert.assertEquals(
            "Jack",
            VelocitySessions.parse("username=Jack&serverId=-1b")
                .get("username"));
        Assert.assertNull(VelocitySessions.parse(null));
        for (String query : List.of(
            "username=Jack",
            "serverId=1",
            "username=Jack&serverId=1&serverId=2",
            "username=Jack&serverId=1&username=Jill",
            "username=%00&serverId=1",
            "username=%&serverId=1",
            "username=Jack&serverId=x",
            "username=Jack&serverId=" + "1".repeat(41))) {
            Assert.assertNull(VelocitySessions.parse(query));
        }
    }
}
