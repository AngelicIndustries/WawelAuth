package industries.angelic.wawelauth.wawelclient;

import java.io.File;
import java.nio.file.Files;
import java.util.UUID;

import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import industries.angelic.wawelauth.client.picker.AccountPicker.Row;
import industries.angelic.wawelauth.wawelclient.WorldAccountResolver.Source;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.data.ProviderType;
import industries.angelic.wawelauth.wawelclient.lan.LanProviders;

public class WorldChoiceTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void lanAccessIsPerWorldAndCustomProvidersRequireOptIn() throws Exception {
        File home = temp.newFolder();
        File world = temp.newFolder();
        File other = temp.newFolder();
        try (AccountStore store = new AccountStore(home, home, ignored -> {})) {
            ClientProvider custom = new ClientProvider();
            custom.setName("Example");
            custom.setType(ProviderType.CUSTOM);
            custom.setApiRoot("https://example.org");
            custom.setAuthServerUrl("https://example.org/authserver");
            custom.setSessionServerUrl("https://example.org/sessionserver");
            store.registry.persistProvider(custom);
            Assert.assertFalse(LanProviders.letsOthersIn(world));
            Assert.assertTrue(
                LanProviders.accepted(world, store.registry)
                    .stream()
                    .allMatch(provider -> provider.getType() == ProviderType.DEFAULT));
            LanProviders.setAccepted(world, custom, true);
            LanProviders.setLetsOthersIn(world, true);
            Assert.assertTrue(LanProviders.letsOthersIn(world));
            Assert.assertFalse(LanProviders.letsOthersIn(other));
            Assert.assertTrue(
                LanProviders.toFallbacks(LanProviders.accepted(world, store.registry))
                    .stream()
                    .anyMatch(
                        provider -> custom.getSessionServerUrl()
                            .equals(provider.getSessionServerUrl())));
            Assert.assertFalse(
                LanProviders.accepted(other, store.registry)
                    .stream()
                    .anyMatch(
                        provider -> custom.getName()
                            .equals(provider.getName())));
            LanProviders.setAccepted(world, custom, false);
            LanProviders.setLetsOthersIn(world, false);
            Assert.assertFalse(LanProviders.letsOthersIn(world));
            Assert.assertTrue(
                WorldAuthSettings.load(world)
                    .getLanProviders()
                    .isEmpty());
        }
    }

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
    public void worldAndPendingPicksOverrideTheStoreDefaultAndDroppingItIsPerSave() throws Exception {
        File home = temp.newFolder();
        File world = temp.newFolder();
        File other = temp.newFolder();
        File defaults = new File(home, "singleplayer_account.json");
        Row launcher = Row.launcher("Launcher", UUID.randomUUID(), "Example");
        long initial;
        try (AccountStore store = new AccountStore(home, home, ignored -> {})) {
            Assert.assertFalse(defaults.exists());
            initial = store.accounts.create(OfflineAccount.create("Original"));
        }
        Files.writeString(defaults.toPath(), "{\"accountId\":" + initial + "}");
        try (AccountStore store = new AccountStore(home, home, ignored -> {})) {
            WorldChoice creation = new WorldChoice(null);
            WorldChoice saved = new WorldChoice(world);
            var worlds = store.worlds;
            var fallback = worlds.resolve(creation, () -> launcher, () -> null);
            Assert.assertEquals(Source.DEFAULT, fallback.source);
            Assert.assertFalse(fallback.canDrop(true));
            Assert.assertEquals(initial, fallback.row.id);
            long override = store.accounts.create(OfflineAccount.create("Personal"));
            var picker = creation.open(store.manager);
            Assert.assertEquals(-1L, picker.selectedId);
            Assert.assertTrue(
                creation.select(
                    store.manager,
                    picker,
                    picker.rows.stream()
                        .filter(row -> row.id == override)
                        .findFirst()
                        .get()));
            Assert.assertEquals(override, worlds.resolve(creation, () -> launcher, () -> null).row.id);
            creation.created(world, store.manager);
            var active = worlds.resolve(saved, () -> launcher, () -> null);
            Assert.assertEquals(Source.WORLD, active.source);
            Assert.assertEquals(override, active.row.id);
            Assert.assertEquals(initial, worlds.fallback(world, () -> launcher, () -> null).row.id);
            worlds.drop(saved, fallback);
            Assert.assertEquals(override, saved.current(store.manager).id);
            worlds.drop(saved, active);
            var inherited = worlds.resolve(saved, () -> launcher, () -> null);
            Assert.assertEquals(initial, inherited.row.id);
            worlds.drop(saved, inherited);
            Assert.assertSame(launcher, worlds.resolve(saved, () -> launcher, () -> null).row);
            Assert.assertEquals(initial, worlds.resolve(new WorldChoice(other), () -> launcher, () -> null).row.id);
            Assert.assertEquals(initial, worlds.resolve(creation, () -> launcher, () -> null).row.id);
        }
        try (AccountStore reopened = new AccountStore(home, home, ignored -> {})) {
            Assert.assertSame(launcher, reopened.worlds.fallback(world, () -> launcher, () -> null).row);
            Assert.assertEquals(initial, reopened.worlds.fallback(other, () -> launcher, () -> null).row.id);
        }
    }

    @Test
    public void automaticFollowsTheLauncherOnlyWhenProviderAndProfileMatch() throws Exception {
        File home = temp.newFolder();
        try (AccountStore store = new AccountStore(home, home, ignored -> {})) {
            long id = store.accounts.create(OfflineAccount.create("Player"));
            var imported = store.manager.getAccount(id);
            Row launcher = Row.launcher("Player", imported.getProfileUuid(), imported.getProviderName());
            var worlds = store.worlds;
            var original = worlds.fallback(null, () -> launcher, () -> null);
            Assert.assertSame(launcher, original.row);
            Assert.assertNull(original.owner());
            var pick = worlds.fallback(null, () -> launcher, () -> imported);
            Assert.assertEquals(Source.LAUNCHER, pick.source);
            Assert.assertEquals(id, pick.row.id);
            Assert.assertFalse(pick.canDrop(false));
            for (Row other : new Row[] { Row.launcher("Player", launcher.uuid, "Other"),
                Row.launcher("Player", UUID.randomUUID(), launcher.provider),
                Row.launcher("Player", launcher.uuid, null) }) {
                Assert.assertSame(other, worlds.fallback(null, () -> other, () -> imported).row);
            }
            imported.setStatus(AccountStatus.EXPIRED);
            Assert.assertSame(launcher, worlds.fallback(null, () -> launcher, () -> imported).row);
            store.accounts.update(imported);
            File world = temp.newFolder();
            WorldAuthSettings.setAccount(world, imported);
            var pinned = worlds.resolve(new WorldChoice(world), () -> launcher, () -> imported);
            Assert.assertEquals(Source.WORLD, pinned.source);
            Assert.assertEquals(id, pinned.owner().id);
            Assert.assertEquals(AccountStatus.EXPIRED, pinned.owner().status);
        }
    }

    @Test
    public void missingHistoricalDefaultAndMalformedUuidNeverMatchByDisplayName() throws Exception {
        File home = temp.newFolder();
        File world = temp.newFolder();
        File file = new File(home, "singleplayer_account.json");
        Files.writeString(file.toPath(), "{\"accountId\":1}");
        try (AccountStore store = new AccountStore(home, home, ignored -> {})) {
            var player = OfflineAccount.create("Player");
            store.accounts.create(player);
            Row launcher = Row.launcher("Player", UUID.randomUUID(), "Other");
            Assert.assertSame(launcher, store.worlds.fallback(world, () -> launcher, () -> null).row);
            WorldAuthSettings.setAccount(world, player);
            var data = WorldAuthSettings.load(world);
            data.account.uuid = "invalid";
            WorldAuthSettings.save(world, data);
            Assert.assertNull(WorldAuthSettings.account(world, store.manager));
            data.account.uuid = null;
            WorldAuthSettings.save(world, data);
            Assert.assertEquals(
                player.getProfileUuid(),
                WorldAuthSettings.account(world, store.manager)
                    .getProfileUuid());
            store.accounts.create(OfflineAccount.create("player"));
            Assert.assertNull(WorldAuthSettings.account(world, store.manager));
            WorldAuthSettings.setAccount(world, player);
            Assert.assertEquals(
                player.getProfileUuid(),
                WorldAuthSettings.account(world, store.manager)
                    .getProfileUuid());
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
