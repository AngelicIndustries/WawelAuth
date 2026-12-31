package industries.angelic.wawelauth.wawelclient;

import java.io.File;
import java.nio.file.Files;
import java.sql.DriverManager;
import java.util.UUID;

import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;

public class AccountStoreTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void independentClientsSeeSameProviderAndIdentity() throws Exception {
        File home = temp.newFolder();
        UUID uuid = UUID.randomUUID();
        try (AccountStore first = new AccountStore(home, home, ignored -> {});
            AccountStore other = new AccountStore(home, home, ignored -> {})) {
            var provider = first.registry.getProvider(BuiltinProviders.ELY_BY_PROVIDER_NAME);
            ClientAccount account = new ClientAccount();
            account.setProviderName(provider.getName());
            account.setUserUuid("fixture-user");
            account.setAccessToken("fixture");
            account.setStatus(AccountStatus.VALID);
            account.setProfileName("Player");
            account.setProfileUuid(uuid);
            long id = first.accounts.create(account);
            var providers = TrustedProvider.configured(other.registry);
            Assert.assertTrue(
                providers.stream()
                    .anyMatch(
                        p -> p.issuer()
                            .equals("https://sessionserver.mojang.com")));
            var picker = AccountSelection.picker(other, -1, providers);
            Assert.assertEquals(1, picker.rows.size());
            var selection = AccountSelection.choose(other, picker, picker.rows.get(0), -1, false);
            Assert.assertEquals(uuid, selection.profile);
            Assert.assertEquals(id, selection.id);
            Assert.assertNull(
                AccountSelection.restore(
                    other,
                    id,
                    "changed",
                    "server",
                    uuid.toString(),
                    selection.provider.issuer(),
                    selection.provider.auth()));
            Assert.assertNull(
                AccountSelection
                    .restore(other, id, "server", "server", uuid.toString(), "different", selection.provider.auth()));
            Assert.assertNotNull(
                AccountSelection.restore(
                    other,
                    id,
                    "server",
                    "server",
                    uuid.toString(),
                    selection.provider.issuer(),
                    selection.provider.auth()));
            var next = AccountSelection.picker(other, id, providers);
            first.accounts.delete(id);
            Assert.assertNull(AccountSelection.choose(other, next, next.rows.get(0), id, false));
            Assert.assertNull(AccountSelection.resolve(other, id));
        }
    }

    @Test
    public void localOptOutKeepsDataInsideTheInstance() throws Exception {
        File config = temp.newFolder();
        Files.writeString(new File(config, "local.json").toPath(), "{\"useOsConfigDir\":false}");
        try (AccountStore store = AccountStore.open(config, ignored -> {})) {
            Assert.assertTrue(new File(config, "client/accounts.db").isFile());
            Assert.assertTrue(
                store.manager.listAccounts()
                    .isEmpty());
        }
    }

    @Test
    public void futureSchemaIsLeftAlone() throws Exception {
        File home = temp.newFolder();
        String url = "jdbc:sqlite:" + new File(home, "accounts.db");
        Class.forName("org.sqlite.JDBC");
        try (var connection = DriverManager.getConnection(url); var statement = connection.createStatement()) {
            statement.execute("PRAGMA user_version=999");
        }
        Assert.assertThrows(RuntimeException.class, () -> new AccountStore(home, home, ignored -> {}));
        try (var connection = DriverManager.getConnection(url);
            var statement = connection.createStatement();
            var rows = statement.executeQuery("PRAGMA user_version")) {
            Assert.assertTrue(rows.next());
            Assert.assertEquals(999, rows.getInt(1));
        }
        Assert.assertFalse(new File(home, "default-providers").exists());
    }
}
