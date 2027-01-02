package industries.angelic.wawelauth.wawelclient;

import java.io.File;
import java.util.UUID;

import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;

public class LauncherImportProfileTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final String provider = BuiltinProviders.MOJANG_PROVIDER_NAME;
    private final UUID profile = UUID.randomUUID();
    private final LauncherImportProfile offer = new LauncherImportProfile(provider, profile, "Player");

    @Test
    public void suppressionFollowsTheProfileOnlyInThisStore() throws Exception {
        File directory = folder.newFolder();
        Assert.assertFalse(offer.suppressed(directory));
        offer.suppress(directory);
        Assert.assertTrue(new LauncherImportProfile(provider, profile, "Renamed").suppressed(directory));
        Assert.assertFalse(new LauncherImportProfile("Other", profile, "Player").suppressed(directory));
        Assert.assertFalse(new LauncherImportProfile(provider, UUID.randomUUID(), "Player").suppressed(directory));
        Assert.assertFalse(offer.suppressed(folder.newFolder()));
    }

    @Test
    public void acceptingAndReopeningStoresOnlyOnePublicReference() throws Exception {
        long id;
        try (AccountStore store = new AccountStore(folder.getRoot(), folder.getRoot(), ignored -> {})) {
            Assert.assertNull(offer.accept(store, new TrustedProvider(provider, "https://example.org")));
            Assert.assertNull(offer.existing(store));
            id = offer.accept(store, offer.destination(store)).id;
            Assert.assertTrue(
                offer.existing(store)
                    .launcherOnly());
            Assert.assertFalse(
                offer.existing(store)
                    .invalidateOnRemoval());
            Assert.assertEquals(AccountStatus.VALID, store.manager.getAccountStatus(id));
        }
        try (AccountStore store = new AccountStore(folder.getRoot(), folder.getRoot(), ignored -> {})) {
            Assert.assertNotEquals(AccountStatus.VALID, store.manager.getAccountStatus(id));
            Assert.assertEquals(id, offer.accept(store, offer.destination(store)).id);
            Assert.assertEquals(
                1,
                store.manager.listAccounts()
                    .size());
        }
    }

    @Test
    public void renameCannotOverwriteAnIndependentSignIn() throws Exception {
        try (AccountStore store = new AccountStore(folder.getRoot(), folder.getRoot(), ignored -> {})) {
            AccountSelection first = offer.accept(store, offer.destination(store));
            Assert.assertTrue(first.launcherOnly);
            LauncherImportProfile renamed = new LauncherImportProfile(provider, profile, "Renamed");
            AccountSelection second = renamed.accept(store, renamed.destination(store));
            Assert.assertEquals(first.id, second.id);
            Assert.assertEquals("Renamed", second.name);
            ClientAccount stale = offer.existing(store);
            ClientAccount managed = offer.existing(store);
            managed.setAccessToken("synthetic");
            managed.setStatus(AccountStatus.VALID);
            store.accounts.update(managed);
            Assert.assertFalse(store.accounts.renameLauncherProfile(stale, "Stale"));
            AccountSelection existing = offer.accept(store, offer.destination(store));
            Assert.assertFalse(existing.launcherOnly);
            Assert.assertEquals("Renamed", existing.name);
        }
    }

    @Test
    public void onlyTheOfferedAccountAndDestinationCanBecomeDefault() throws Exception {
        try (AccountStore store = new AccountStore(folder.getRoot(), folder.getRoot(), ignored -> {})) {
            TrustedProvider destination = offer.destination(store);
            Assert.assertNotNull(destination);
            Assert.assertNull(offer.existing(store));
            ClientAccount account = OfflineAccount.create("Player");
            account.setProviderName(provider);
            account.setStatus(AccountStatus.VALID);
            long other = store.accounts.create(account);
            Assert.assertNull(offer.selection(store, destination, other));
            account.setProfileUuid(profile);
            account.setUserUuid(profile.toString());
            account.setProfileName("Renamed");
            long id = store.accounts.create(account);
            Assert.assertEquals(
                id,
                offer.existing(store)
                    .getId());
            Assert.assertEquals("Renamed", offer.selection(store, destination, id).name);
            Assert.assertNull(offer.selection(store, new TrustedProvider(provider, "https://example.org"), id));
            Assert.assertNull(new LauncherImportProfile("Other", profile, "Player").existing(store));
            account.setId(id);
            account.setStatus(AccountStatus.EXPIRED);
            store.accounts.update(account);
            Assert.assertNull(offer.selection(store, destination, id));
            store.accounts.delete(id);
            Assert.assertNull(offer.selection(store, destination, id));
        }
    }
}
