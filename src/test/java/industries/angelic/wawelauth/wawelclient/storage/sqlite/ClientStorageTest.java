package industries.angelic.wawelauth.wawelclient.storage.sqlite;

import java.util.UUID;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.data.ProviderType;
import industries.angelic.wawelauth.wawelcore.data.SkinModel;

public class ClientStorageTest {

    @Rule
    public final TemporaryFolder directory = new TemporaryFolder();

    private ClientDatabase db;
    private SqliteClientProviderDAO providers;
    private SqliteClientAccountDAO accounts;

    @Before
    public void open() throws Exception {
        db = new ClientDatabase(directory.newFile("accounts.sqlite"));
        db.initialize();
        providers = new SqliteClientProviderDAO(db);
        accounts = new SqliteClientAccountDAO(db);
        addProvider("A", 20);
        addProvider("B", 10);
    }

    @After
    public void close() {
        db.close();
    }

    @Test
    public void boundAndUnboundAccountsStaySeparate() {
        ClientAccount a = addAccount("A", 10);
        addAccount("B", 20);
        Assert.assertEquals(
            a.getId(),
            accounts.findUnboundByProviderAndUser("A", "user")
                .getId());
        Assert.assertNull(
            accounts.findById(a.getId())
                .getLocalSkinModel());
        UUID profile = UUID.randomUUID();
        a.setProfileUuid(profile);
        a.setProfileName("Alex");
        a.setLocalSkinModel(SkinModel.SLIM);
        a.setLocalCapePath("example.png");
        a.setLastValidatedAt(30);
        accounts.update(a);
        Assert.assertNull(accounts.findUnboundByProviderAndUser("A", "user"));
        Assert.assertNull(accounts.findByProviderAndProfile("B", profile));
        ClientAccount loaded = accounts.findByProviderAndProfile("A", profile);
        Assert.assertEquals(a.getId(), loaded.getId());
        Assert.assertEquals(SkinModel.SLIM, loaded.getLocalSkinModel());
        Assert.assertEquals("example.png", loaded.getLocalCapePath());
        Assert.assertEquals(30, loaded.getLastValidatedAt());
        Assert.assertEquals(10, loaded.getCreatedAt());
        Assert.assertEquals(3, accounts.writes());
        Assert.assertEquals(
            a.getId(),
            accounts.listAll()
                .get(0)
                .getId());
        accounts.delete(a.getId());
        Assert.assertNull(accounts.findById(a.getId()));
        Assert.assertEquals(1, accounts.count());
        accounts.deleteByProvider("B");
        Assert.assertEquals(0, accounts.count());
        Assert.assertEquals(5, accounts.writes());
    }

    @Test
    public void renameMovesOnlyTheSelectedProviderAndItsAccounts() {
        addAccount("A", 10);
        addAccount("B", 20);
        Assert.assertEquals(
            "B",
            providers.listAll()
                .get(0)
                .getName());
        ClientProvider a = providers.findByName("A");
        Assert.assertNull(a.getProxyPort());
        a.setProxyPort(8080);
        providers.update(a);
        providers.rename("A", "North");
        Assert.assertNull(providers.findByName("A"));
        Assert.assertEquals(2, providers.count());
        Assert.assertEquals(
            Integer.valueOf(8080),
            providers.findByName("North")
                .getProxyPort());
        Assert.assertEquals(
            "https://example.invalid/A",
            providers.findByName("North")
                .getApiRoot());
        Assert.assertEquals(
            1,
            accounts.findByProvider("North")
                .size());
        Assert.assertNull(accounts.findByProviderAndUser("A", "user"));
        Assert.assertEquals(
            10,
            accounts.findByProviderAndUser("North", "user")
                .getCreatedAt());
        providers.delete("North");
        Assert.assertEquals(1, accounts.count());
        Assert.assertEquals(
            "B",
            accounts.listAll()
                .get(0)
                .getProviderName());
    }

    private void addProvider(String name, long time) {
        ClientProvider p = new ClientProvider();
        p.setName(name);
        p.setType(ProviderType.CUSTOM);
        p.setApiRoot("https://example.invalid/" + name);
        p.setAuthServerUrl(p.getApiRoot() + "/authserver");
        p.setSessionServerUrl(p.getApiRoot() + "/sessionserver");
        p.setCreatedAt(time);
        providers.create(p);
    }

    private ClientAccount addAccount(String provider, long time) {
        ClientAccount a = new ClientAccount();
        a.setProviderName(provider);
        a.setUserUuid("user");
        a.setAccessToken("fixture");
        a.setStatus(AccountStatus.VALID);
        a.setCreatedAt(time);
        a.setLastValidatedAt(time);
        a.setId(accounts.create(a));
        return a;
    }
}
