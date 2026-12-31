package industries.angelic.wawelauth.forge1201.client;

import java.util.UUID;

import industries.angelic.wawelauth.wawelclient.oauth.DeviceAuthorization.LoginResult;
import industries.angelic.wawelauth.forge1201.mixin.ClientHello;
import net.minecraft.SharedConstants;
import net.minecraft.client.multiplayer.ServerData;
import org.junit.Test;

import static org.junit.Assert.*;

public class ClientConnectionTest {
    @Test
    public void captureSelectionBeforeChannelActivationAndKeepItAcrossSwitches() {
        // Exercise the mixin storage directly. The connector has no Netty channel at this point.
        var first = new ClientHello() {};
        var second = new ClientHello() {};
        SharedConstants.tryDetectVersion();
        var server = new ServerData("Test", "127.0.0.1:25252", false);
        var alpha = account("Alpha");
        var beta = account("Beta");
        try {
            ClientAccounts.select(server, alpha);
            assertSame(alpha, ClientAccounts.attach(first, server));
            ClientAccounts.select(server, beta);
            assertSame(beta, ClientAccounts.attach(second, server));
            ClientAccounts.select(server, null);
            assertSame(alpha, first.wawelauth$account());
            assertSame(beta, second.wawelauth$account());
            var launcher = new ClientHello() {};
            assertNull(ClientAccounts.attach(launcher, server));
            assertNull(launcher.wawelauth$account());
        } finally {
            ClientAccounts.select(server, null);
        }
    }

    private static ClientAccount account(String name) {
        return ClientAccount.authorized(new TrustedProvider(name, "https://example.org"),
            new LoginResult(name, UUID.randomUUID(), "fixture", null, null));
    }
}
