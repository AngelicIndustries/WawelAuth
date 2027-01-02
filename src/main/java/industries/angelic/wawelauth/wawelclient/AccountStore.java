package industries.angelic.wawelauth.wawelclient;

import java.io.File;
import java.util.function.Consumer;

import industries.angelic.wawelauth.wawelclient.http.YggdrasilHttpClient;
import industries.angelic.wawelauth.wawelclient.storage.ClientProviderDAO;
import industries.angelic.wawelauth.wawelclient.storage.sqlite.ClientDatabase;
import industries.angelic.wawelauth.wawelclient.storage.sqlite.SqliteClientAccountDAO;
import industries.angelic.wawelauth.wawelclient.storage.sqlite.SqliteClientProviderDAO;
import industries.angelic.wawelauth.wawelcore.config.LocalConfig;

/** Both clients open the same providers and accounts. Server choices belong to the game instance. */
public final class AccountStore implements AutoCloseable {

    public final File dataDir;
    public final File configDir;
    final ClientDatabase database;
    final SqliteClientAccountDAO accounts;
    final ClientProviderDAO providers;
    public final YggdrasilHttpClient http;
    public final ProviderRegistry registry;
    public final AccountManager manager;
    public final WorldAccountResolver worlds;

    public static AccountStore open(File localConfigDir, Consumer<AccountManager> onRemoval) {
        return open(localConfigDir, ClientSettings.load(localConfigDir), onRemoval);
    }

    public static AccountStore open(File localConfigDir, LocalConfig local, Consumer<AccountManager> onRemoval) {
        File configDir = local.isUseOsConfigDir() ? OsConfigDir.resolve() : localConfigDir;
        return new AccountStore(dataDirectory(configDir, local), configDir, onRemoval);
    }

    public static File dataDirectory(File configDir, LocalConfig local) {
        return local != null && local.isUseOsConfigDir() ? configDir : new File(configDir, "client");
    }

    public AccountStore(File dataDir, File configDir, Consumer<AccountManager> onRemoval) {
        this.dataDir = dataDir;
        this.configDir = configDir;
        database = new ClientDatabase(new File(dataDir, "accounts.db"));
        try {
            database.initialize();
            providers = new SqliteClientProviderDAO(database);
            accounts = new SqliteClientAccountDAO(database);
            http = new YggdrasilHttpClient();
            manager = new AccountManager(accounts, providers, http);
            registry = new ProviderRegistry(providers, http, configDir, () -> onRemoval.accept(manager));
            registry.ensureDefaultProviders();
            manager.setProviderRegistry(registry);
            worlds = new WorldAccountResolver(manager, dataDir);
        } catch (RuntimeException | Error failure) {
            database.close();
            throw failure;
        }
    }

    @Override
    public void close() {
        try {
            manager.shutdown();
        } finally {
            database.close();
        }
    }
}
