package industries.angelic.wawelauth.wawelclient;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.client.picker.ManualServerLogin;
import industries.angelic.wawelauth.client.picker.ServerLoginBinding;
import industries.angelic.wawelauth.client.picker.ServerLoginBinding.Assistance;

public class ServerLoginNbtTest {

    private static final String ADDRESS = "one.invalid:25565";

    @Test
    public void oneSettingFollowsTheSavedServerAndIgnoresAccountChanges() {
        NBTTagCompound row = entry();
        for (Assistance mode : Assistance.values()) {
            ServerLoginNbt.write(row, mode.bind(ADDRESS));
            row.setLong("wawelAccountId", 99L);
            Assert.assertEquals(mode, Assistance.current(ServerLoginNbt.read(row), ADDRESS));
            row.removeTag("wawelAccountId");
            Assert.assertEquals(mode, Assistance.current(ServerLoginNbt.read(row), ADDRESS));
            Assert.assertEquals(Assistance.AUTO, Assistance.current(ServerLoginNbt.read(row), "one.invalid:25566"));
            Assert.assertEquals(mode != Assistance.AUTO, row.hasKey("wawelServerLogin"));
        }
    }

    private NBTTagCompound entry() {
        NBTTagCompound entry = new NBTTagCompound();
        entry.setString("ip", ADDRESS);
        entry.setString("name", "Example");
        entry.setLong("wawelAccountId", 12L);
        entry.setString("wawelProviderName", "Alpha");
        return entry;
    }

    @Test
    public void clearingSignInHelpPreservesTheGameAccount() {
        NBTTagCompound entry = entry();
        Assert.assertNull(ServerLoginNbt.read(entry));
        ServerLoginNbt.write(entry, null);
        Assert.assertEquals(entry(), entry);
        for (ManualServerLogin choice : ManualServerLogin.values()) {
            ServerLoginNbt.write(entry, choice.bind(ADDRESS));
            Assert.assertEquals(choice, ManualServerLogin.current(ServerLoginNbt.read(entry), ADDRESS));
        }
        ServerLoginNbt.write(entry, null);
        Assert.assertEquals(entry(), entry);
    }

    @Test
    public void changingAddressDropsOnlyTheReminderEvenWithoutAnAccountOrigin() {
        NBTTagCompound entry = entry();
        ServerLoginBinding binding = ManualServerLogin.REGISTER.bind(ADDRESS);
        ServerLoginNbt.write(entry, binding);
        entry.setString("name", "Renamed");
        Assert.assertNotNull(ServerLoginNbt.read(entry));
        entry.setString("ip", "two.invalid:25565");
        Assert.assertNull(ServerLoginNbt.read(entry));
        ServerLoginNbt.write(entry, binding);
        Assert.assertFalse(entry.hasKey("wawelServerLogin"));
        Assert.assertEquals(12L, entry.getLong("wawelAccountId"));
    }

    @Test
    public void sameAddressDoesNotAssociateDifferentEntriesOrDependOnTheAccount() {
        NBTTagCompound first = entry();
        NBTTagCompound second = entry();
        ServerLoginNbt.write(first, ManualServerLogin.SIGN_IN.bind(ADDRESS));
        first.removeTag("wawelAccountId");
        first.removeTag("wawelProviderName");
        Assert.assertNotNull(ServerLoginNbt.read(first));
        Assert.assertNull(ServerLoginNbt.read(second));
    }

    @Test
    public void malformedUnknownAndIncompleteRecordsAreIgnored() {
        NBTTagCompound entry = entry();
        entry.setString("wawelServerLogin", "wrong type");
        Assert.assertNull(ServerLoginNbt.read(entry));
        NBTTagCompound login = new NBTTagCompound();
        entry.setTag("wawelServerLogin", login);
        login.setString("integration", "manual");
        Assert.assertNull(ServerLoginNbt.read(entry));
        login.setString("target", ADDRESS);
        login.setInteger("hint", 1);
        Assert.assertNull(ServerLoginNbt.read(entry));
        login.setString("hint", "arbitrary text");
        Assert.assertNull(ServerLoginNbt.read(entry));
        login.removeTag("hint");
        login.setString("integration", "fixture");
        Assert.assertNull(ServerLoginNbt.read(entry));
    }
}
