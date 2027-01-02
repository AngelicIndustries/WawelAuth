package industries.angelic.wawelauth.mc1201.client;

import static org.junit.Assert.*;

import industries.angelic.wawelauth.client.picker.ServerLoginBinding;
import industries.angelic.wawelauth.mc1201.mixin.ServerAccount;
import net.minecraft.nbt.CompoundTag;
import org.junit.Test;

public class ServerBindingTest {
    @Test public void cleanupOnlyRemovesTheMissingAccount() {
        var tag = new CompoundTag();
        tag.putString("ip", "server");
        tag.putBoolean("hidden", true);
        tag.putString("otherMod", "opaque");
        new ServerBinding.Local("server", "ab".repeat(32)).write(tag, "server");
        var original = tag.copy();
        var account = new ServerBinding(8, "server", "profile", "issuer", "auth");
        account.write(tag);
        assertFalse(ServerBinding.prune(tag, java.util.Set.of(8L)));
        assertEquals(account, ServerBinding.read(tag));
        assertTrue(ServerBinding.prune(tag, java.util.Set.of(9L)));
        assertEquals(original, tag);
        assertFalse(ServerBinding.prune(tag, java.util.Set.of()));

        var launcher = ServerBinding.launcher("server");
        launcher.write(tag);
        assertFalse(ServerBinding.prune(tag, java.util.Set.of()));
        assertEquals(launcher, ServerBinding.read(tag));
    }

    @Test public void editingAddressThenChangingItBackDoesNotReviveThePreviousServer() {
        String address = "server:25565";
        var entry = new ServerAccount() {};
        var account = new ServerBinding(8, address, "profile", "issuer", "auth");
        var local = new ServerBinding.Local(address, "ab".repeat(32));
        var route = new ServerProxy(address, null);
        var forms = ServerLoginBinding.Assistance.AUTHME.bind(address);
        entry.wawelauth$setBinding(account);
        entry.wawelauth$localProvider(local);
        entry.wawelauth$route(route);
        entry.wawelauth$forms(forms);

        ServerBinding.discardRetargeted(entry, address);
        assertSame(account, entry.wawelauth$getBinding());
        assertSame(local, entry.wawelauth$localProvider());
        assertSame(route, entry.wawelauth$route());
        assertSame(forms, entry.wawelauth$forms());

        ServerBinding.discardRetargeted(entry, "server:25566");
        ServerBinding.discardRetargeted(entry, address);
        assertNull(entry.wawelauth$getBinding());
        assertNull(entry.wawelauth$localProvider());
        assertNull(entry.wawelauth$route());
        assertNull(entry.wawelauth$forms());
    }

    @Test public void staleLauncherInSavedDataDoesNotDiscardAnUnrelatedCurrentRoute() {
        var tag = new CompoundTag();
        ServerBinding.launcher("old").write(tag);
        var entry = new ServerAccount() {};
        var route = new ServerProxy("current", null);
        entry.wawelauth$setBinding(ServerBinding.read(tag));
        entry.wawelauth$route(route);
        ServerBinding.discardRetargeted(entry, "current");
        assertNull(entry.wawelauth$getBinding());
        assertSame(route, entry.wawelauth$route());
    }

    @Test public void launcherSurvivesReloadButDoesNotFollowAnAddressEdit() {
        var tag = new CompoundTag();
        assertNull(ServerBinding.read(tag));
        ServerBinding.launcher("local:1234").write(tag);
        assertFalse(tag.contains("wawelAccountId"));
        var choice = ServerBinding.read(tag);
        assertTrue(choice.isLauncher("local:1234"));
        assertFalse(choice.isLauncher("local:4321"));
    }

    @Test public void localReferenceTracksVerifiedServerEvenWithoutAnAccount() {
        var tag = new CompoundTag();
        var local = new ServerBinding.Local("server", "ab".repeat(32));
        local.write(tag, "server");
        assertNull(ServerBinding.read(tag));
        assertEquals(local, ServerBinding.Local.read(tag, "server"));
        assertNull(ServerBinding.Local.read(tag, "other"));
        tag.putString("wawelLocalFingerprint", "bogus");
        assertNull(ServerBinding.Local.read(tag, "server"));
        var retargeted = new CompoundTag();
        local.write(retargeted, "other");
        assertTrue(retargeted.isEmpty());
    }

    @Test public void storedAccountAndLauncherAreDistinct() {
        var tag = new CompoundTag();
        var account = new ServerBinding(8, "server", "profile", "issuer", "auth");
        account.write(tag);
        assertEquals(account, ServerBinding.read(tag));
        assertFalse(ServerBinding.read(tag).isLauncher("server"));
        tag.putLong("wawelAccountId", -2);
        assertNull(ServerBinding.read(tag));
    }
}
