package industries.angelic.wawelauth.forge1201.client;

import static org.junit.Assert.*;

import java.util.Optional;
import java.util.UUID;

import industries.angelic.wawelauth.wawelclient.AccountStore;
import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import net.minecraft.client.User;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;

import industries.angelic.wawelauth.forge1201.mixin.ClientHello;
import industries.angelic.wawelauth.wawelclient.AccountSelection;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import net.minecraft.SharedConstants;
import net.minecraft.client.multiplayer.ServerData;
import org.junit.Test;

public class ClientConnectionTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void onlyAnExactMicrosoftProfileCanKeepVanillaChat() throws Exception {
        var uuid = UUID.randomUUID();
        var user = new User("Test", uuid.toString(), "", Optional.empty(), Optional.empty(), User.Type.MSA);
        try (var store = new AccountStore(folder.getRoot(), folder.getRoot(), ignored -> {})) {
            var microsoft = TrustedProvider.configured(store.registry).stream()
                .filter(p -> BuiltinProviders.isMojangProvider(p.name())).findFirst().orElseThrow();
            var saved = new AccountSelection(1, uuid, "Test", microsoft);
            var same = new ClientAccount(saved, user);
            assertTrue(same.nativeChat());
            assertTrue(ClientAccounts.matchesLauncher(saved, saved, user));
            assertFalse(ClientAccounts.matchesLauncher(saved, null, user));
            assertFalse(ClientAccounts.matchesLauncher(saved, saved,
                new User("Test", UUID.randomUUID().toString(), "", Optional.empty(), Optional.empty(), User.Type.MSA)));
            assertFalse(ClientAccounts.matchesLauncher(saved,
                new AccountSelection(1, uuid, "Test", new TrustedProvider(microsoft.name(), "https://example.org")), user));
            assertSame(saved, same.selection);
            assertFalse(new ClientAccount(saved, null).nativeChat());
            assertFalse(ChatPolicy.nativeProfile(saved,
                new User("Test", uuid.toString(), "", Optional.empty(), Optional.empty(), User.Type.LEGACY)));
            assertFalse(ChatPolicy.nativeProfile(new AccountSelection(2, UUID.randomUUID(), "Test", microsoft), user));
            assertFalse(ChatPolicy.nativeProfile(new AccountSelection(2, uuid, "Other", microsoft), user));
            assertFalse(ChatPolicy.nativeProfile(new AccountSelection(2, uuid, "Test",
                new TrustedProvider(microsoft.name(), "https://example.org")), user));
            assertFalse(ChatPolicy.nativeProfile(new AccountSelection(2, uuid, "Test",
                new TrustedProvider("Other", "https://example.org")), user));
            var property = "minecraft.api.session.host";
            var original = System.setProperty(property, "https://example.org/sessionserver");
            try {
                assertFalse(ChatPolicy.nativeProfile(saved, user));
            } finally {
                if (original == null) System.clearProperty(property);
                else System.setProperty(property, original);
            }
        }
    }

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
        assertNull(ClientAccounts.attach(launcher, null, null));
        assertNull(launcher.wawelauth$account());
        var tag = new net.minecraft.nbt.CompoundTag();
        var binding = ServerBinding.of(server, alpha.selection);
        binding.write(tag);
        assertEquals(binding, ServerBinding.read(tag));
        assertEquals(5, tag.size());
    }

    private static ClientAccount account(String name) {
        return new ClientAccount(new AccountSelection(1, UUID.randomUUID(), name,
            new TrustedProvider(name, "https://example.org")), null);
    }
}
