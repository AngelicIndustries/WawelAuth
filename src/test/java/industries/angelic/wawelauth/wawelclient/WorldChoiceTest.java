package industries.angelic.wawelauth.wawelclient;

import java.io.File;
import java.nio.file.Files;
import java.util.UUID;

import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class WorldChoiceTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void bindingTravelsByProviderAndUuidAndPreservesLanChoices() throws Exception {
        File home = temp.newFolder();
        File world = temp.newFolder();
        WorldAuthSettings.Data data = WorldAuthSettings.load(world);
        data.getLanProviders()
            .put("test", true);
        WorldAuthSettings.save(world, data);
        try (AccountStore store = new AccountStore(home, home, ignored -> {})) {
            long id = store.accounts.create(OfflineAccount.create("Player"));
            WorldChoice creation = new WorldChoice(null);
            var picker = creation.open(store.manager);
            Assert.assertTrue(creation.select(store.manager, picker, picker.rows.get(0)));
            Assert.assertNull(new WorldChoice(null).current(store.manager));
            creation.created(world, store.manager);
            Assert.assertNull(creation.current(store.manager));
            String saved = Files.readString(new File(world, "wawelauth/world.json").toPath());
            Assert.assertFalse(saved.contains("offline:"));
            Assert.assertFalse(saved.contains("accountId"));
            WorldChoice copy = new WorldChoice(world);
            Assert.assertEquals(id, copy.current(store.manager).id);
            store.accounts.delete(id);
            var other = OfflineAccount.create("Player");
            other.setProviderName(BuiltinProviders.ELY_BY_PROVIDER_NAME);
            store.accounts.create(other);
            Assert.assertNull(copy.current(store.manager));
            long replacement = store.accounts.create(OfflineAccount.create("Player"));
            Assert.assertNotEquals(id, replacement);
            Assert.assertEquals(replacement, copy.current(store.manager).id);
            copy.clear(store.manager);
            Assert.assertNull(copy.current(store.manager));
            Assert.assertTrue(
                WorldAuthSettings.load(world)
                    .getLanProviders()
                    .get("test"));
        }
    }

    @Test
    public void removedAccountCannotBeSelectedOrAppliedFromAnOldPicker() throws Exception {
        File home = temp.newFolder();
        File world = temp.newFolder();
        try (AccountStore store = new AccountStore(home, home, ignored -> {})) {
            long id = store.accounts.create(OfflineAccount.create("Player"));
            WorldChoice choice = new WorldChoice(null);
            var first = choice.open(store.manager);
            Assert.assertTrue(choice.select(store.manager, first, first.rows.get(0)));
            var stale = choice.open(store.manager);
            store.accounts.delete(id);
            Assert.assertFalse(choice.select(store.manager, stale, stale.rows.get(0)));
            choice.created(world, store.manager);
            Assert.assertFalse(new File(world, "wawelauth").exists());
        }
    }

    @Test
    public void preUuidSavesKeepTheHostUntilAnotherPlayerFileExists() throws Exception {
        File world = temp.newFolder();
        UUID owner = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        Assert.assertFalse(WorldAuthSettings.hasDifferentHost(world, owner, other));
        Assert.assertTrue(new File(world, "playerdata").mkdir());
        Assert.assertTrue(new File(world, "playerdata/" + owner + ".dat").createNewFile());
        Assert.assertFalse(WorldAuthSettings.hasDifferentHost(world, owner, owner));
        Assert.assertTrue(WorldAuthSettings.hasDifferentHost(world, owner, other));
    }
}
