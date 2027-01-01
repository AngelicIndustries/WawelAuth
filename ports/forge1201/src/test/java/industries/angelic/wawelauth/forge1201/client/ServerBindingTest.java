package industries.angelic.wawelauth.forge1201.client;

import static org.junit.Assert.*;

import net.minecraft.nbt.CompoundTag;
import org.junit.Test;

public class ServerBindingTest {
    @Test public void launcherSurvivesReloadButDoesNotFollowAnAddressEdit() {
        var tag = new CompoundTag();
        assertNull(ServerBinding.read(tag));
        ServerBinding.launcher("local:1234").write(tag);
        assertFalse(tag.contains("wawelAccountId"));
        var choice = ServerBinding.read(tag);
        assertTrue(choice.isLauncher("local:1234"));
        assertFalse(choice.isLauncher("local:4321"));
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
