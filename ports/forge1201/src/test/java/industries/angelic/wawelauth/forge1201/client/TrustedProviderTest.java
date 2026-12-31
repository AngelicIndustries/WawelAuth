package industries.angelic.wawelauth.forge1201.client;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import com.google.gson.JsonObject;
import industries.angelic.wawelauth.wawelclient.ServerCapabilities;
import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.ping.WawelPingPayload;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class TrustedProviderTest {
    private final TrustedProvider trusted = new TrustedProvider("Local name", "https://EXAMPLE.org/Api/");
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    private static ServerCapabilities status(String auth, String session) {
        var server = new FallbackServer();
        server.setName("Remote name");
        server.setSessionServerUrl(session);
        server.setAccountUrl(auth);
        JsonObject data = WawelPingPayload.buildExternalPayload(List.of(server));
        return ServerCapabilities.fromPayload(data, 0);
    }

    @Test
    public void requireBothTrustedEndpointsAndPreservePathCase() {
        String auth = "https://example.org/Api/authserver";
        String session = "https://example.org/Api/sessionserver";
        assertTrue(trusted.acceptedBy(status(auth, session)));
        assertTrue(trusted.acceptedBy(status(null, session + "/")));
        assertFalse(trusted.acceptedBy(status("https://other.org/authserver", session)));
        assertFalse(trusted.acceptedBy(status(auth, "https://other.org/sessionserver")));
        assertFalse(trusted.acceptedBy(status(auth, session.replace("Api", "api"))));
        assertFalse(trusted.acceptedBy(ServerCapabilities.unadvertised(0)));
    }

    @Test
    public void clientConfigurationIsOptInAndNeverStoresCredentials() throws IOException {
        var file = temp.getRoot().toPath().resolve("client-providers.json");
        assertTrue(TrustedProvider.load(file).isEmpty());
        String entry = "{\"name\":\"Local name\",\"apiRoot\":\"https://example.org/Api\"}";
        Files.writeString(file, "{\"providers\":[" + entry + "]}");
        assertEquals(List.of(trusted), TrustedProvider.load(file));
        Files.writeString(file, "{\"providers\":[" + entry + "," + entry + "]}");
        assertThrows(IOException.class, () -> TrustedProvider.load(file));
    }

    @Test
    public void onlyLoopbackFixturesMayUseHttp() {
        new TrustedProvider("Test", "http://127.0.0.1:1234/test");
        for (String url : List.of("http://example.org", "example.org", "https://user@example.org",
                "https://example.org?foo", "https://example.org#fragment", "http://127.0.0.1.example.org")) {
            assertThrows(IllegalArgumentException.class, () -> new TrustedProvider("Test", url));
        }
    }
}
