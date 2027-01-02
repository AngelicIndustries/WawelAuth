package industries.angelic.wawelauth.wawelclient;

import java.io.File;
import java.nio.file.Files;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import industries.angelic.wawelauth.client.picker.AccountPicker.Target;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.ping.WawelPingPayload;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;

public class AccountStoreTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void bindingChecksFollowStoreLifetimeAndObserveOtherInstances() throws Exception {
        File home = temp.newFolder();
        List<Set<Long>> snapshots = new ArrayList<>();
        AccountStore client = new AccountStore(home, home, store -> snapshots.add(store.savedAccountIds()));
        try (client; AccountStore other = new AccountStore(home, home, ignored -> {})) {
            long first = client.accounts.create(OfflineAccount.create("Alice"));
            long second = other.accounts.create(OfflineAccount.create("Bob"));
            Assert.assertTrue(snapshots.isEmpty());
            client.start();
            client.start();
            Assert.assertEquals(Collections.singletonList(Set.of(first, second)), snapshots);
            other.accounts.delete(first);
            client.refreshBindings();
            Assert.assertEquals(Set.of(second), snapshots.get(1));
            client.manager.removeAccount(second)
                .get(5, TimeUnit.SECONDS);
            Assert.assertEquals(3, snapshots.size());
            Assert.assertTrue(
                snapshots.get(2)
                    .isEmpty());
        }
        client.close();
        Assert.assertThrows(IllegalStateException.class, client::start);
    }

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
                    .anyMatch(p -> ProviderEndpoint.MOJANG_SESSION.equals(p.issuer())));
            var picker = AccountSelection.allAccounts(other.manager, Target.SERVER, -1);
            Assert.assertEquals(1, picker.rows.size());
            var selection = AccountSelection.choose(other, picker, picker.rows.get(0), -1, false);
            Assert.assertEquals(uuid, selection.profile);
            Assert.assertEquals(id, selection.id);
            Assert.assertNull(
                AccountSelection
                    .restore(other, id, "changed", "server", uuid.toString(), selection.issuer(), selection.auth()));
            Assert.assertNull(
                AccountSelection
                    .restore(other, id, "server", "server", uuid.toString(), "different", selection.auth()));
            Assert.assertNotNull(
                AccountSelection
                    .restore(other, id, "server", "server", uuid.toString(), selection.issuer(), selection.auth()));
            var next = AccountSelection.allAccounts(other.manager, Target.SERVER, id);
            first.accounts.delete(id);
            Assert.assertNull(AccountSelection.choose(other, next, next.rows.get(0), id, false));
            Assert.assertNull(AccountSelection.resolve(other, id));
        }
    }

    @Test
    public void offlineChoiceBindsOnlyItsVanillaProfileAndHasNoOnlineDestination() throws Exception {
        File home = temp.newFolder();
        try (AccountStore store = new AccountStore(home, home, ignored -> {})) {
            ClientAccount row = OfflineAccount.create("LocalPlayer");
            long id = store.accounts.create(row);
            var picker = AccountSelection.allAccounts(store.manager, Target.JOIN, -1);
            var choice = AccountSelection.choose(store, picker, picker.rows.get(0), -1, false);
            Assert.assertTrue(choice.offline());
            Assert.assertEquals(BuiltinProviders.OFFLINE_PROVIDER_NAME, choice.providerName());
            Assert.assertEquals("", choice.auth());
            Assert.assertNotNull(
                AccountSelection.restore(
                    store,
                    id,
                    "local",
                    "local",
                    row.getProfileUuid()
                        .toString(),
                    choice.issuer(),
                    choice.auth()));
            Assert.assertNull(
                AccountSelection.restore(
                    store,
                    id,
                    "local",
                    "local",
                    row.getProfileUuid()
                        .toString(),
                    ProviderEndpoint.MOJANG_SESSION,
                    choice.auth()));
            Assert.assertThrows(java.io.IOException.class, () -> choice.join(store, "test"));
            row = store.manager.getAccount(id);
            row.setProfileUuid(UUID.randomUUID());
            store.accounts.update(row);
            Assert.assertNull(AccountSelection.resolve(store, id));
        }
    }

    @Test
    public void inferredMicrosoftAuthEndpointMatchesServerAdvertisement() throws Exception {
        File home = temp.newFolder();
        File defaults = new File(home, "default-providers");
        Assert.assertTrue(defaults.mkdir());
        // Construct the expected URLs at runtime so an injector cannot rewrite both sides of the test.
        String session = ProviderEndpoint.configuredKey("sessionserver.mojang.com");
        String services = ProviderEndpoint.configuredKey("api.minecraftservices.com");
        Assert.assertEquals(services, ProviderEndpoint.MINECRAFT_SERVICES);
        Files.writeString(
            new File(defaults, "microsoft.json").toPath(),
            "{\"name\":\"Mojang\",\"sessionServerUrl\":\"" + session + "\",\"servicesUrl\":\"" + services + "\"}");
        try (AccountStore store = new AccountStore(home, home, ignored -> {})) {
            var microsoft = TrustedProvider.from(store.registry.getProvider(BuiltinProviders.MOJANG_PROVIDER_NAME));
            Assert.assertNotNull(microsoft);
            Assert.assertEquals(ProviderEndpoint.configuredKey("authserver.mojang.com"), microsoft.auth());
            Assert.assertEquals(session, microsoft.issuer());
            FallbackServer server = new FallbackServer();
            server.setSessionServerUrl(session);
            var ping = WawelPingPayload.buildExternalPayload(Collections.singletonList(server));
            Assert.assertTrue(microsoft.acceptedBy(ServerCapabilities.fromPayload(ping, 0)));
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
