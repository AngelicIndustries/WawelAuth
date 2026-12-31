package industries.angelic.wawelauth.forge1201.client;

import static org.junit.Assert.*;

import java.util.UUID;

import industries.angelic.wawelauth.forge1201.mixin.ClientHello;
import industries.angelic.wawelauth.wawelclient.AccountSelection;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import net.minecraft.SharedConstants;
import net.minecraft.client.multiplayer.ServerData;
import org.junit.Test;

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
        first.wawelauth$bind(alpha);
        second.wawelauth$bind(beta);
        assertSame(alpha, first.wawelauth$account());
        assertSame(beta, second.wawelauth$account());
        var launcher = new ClientHello() {};
        assertNull(ClientAccounts.attach(launcher, null));
        assertNull(launcher.wawelauth$account());
        var tag = new net.minecraft.nbt.CompoundTag();
        var binding = ServerBinding.of(server, alpha.selection);
        binding.write(tag);
        assertEquals(binding, ServerBinding.read(tag));
        assertEquals(5, tag.size());
    }

    private static ClientAccount account(String name) {
        return new ClientAccount(new AccountSelection(1, UUID.randomUUID(), name,
            new TrustedProvider(name, "https://example.org")));
    }
}
