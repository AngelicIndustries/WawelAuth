package industries.angelic.wawelauth.wawelclient;

import java.io.File;
import java.util.Set;
import java.util.function.Consumer;

import industries.angelic.wawelauth.wawelclient.http.YggdrasilHttpClient;
import industries.angelic.wawelauth.wawelclient.storage.ClientProviderDAO;
import industries.angelic.wawelauth.wawelclient.storage.sqlite.ClientDatabase;
import industries.angelic.wawelauth.wawelclient.storage.sqlite.SqliteClientAccountDAO;
import industries.angelic.wawelauth.wawelclient.storage.sqlite.SqliteClientProviderDAO;
import industries.angelic.wawelauth.wawelcore.WawelCore;
import industries.angelic.wawelauth.wawelcore.config.LocalConfig;

/** Both clients open the same providers and accounts. Server choices belong to the game instance. */
public final class AccountStore implements AutoCloseable {

    public final File dataDir;
    public final File configDir;
    private final ClientDatabase database;
    private final Consumer<AccountStore> pruneBindings;
    private boolean started, closed;
    final SqliteClientAccountDAO accounts;
    final ClientProviderDAO providers;
    public final YggdrasilHttpClient http;
    public final ProviderRegistry registry;
    public final AccountManager manager;
    public final WorldAccountResolver worlds;

    public static AccountStore open(File localConfigDir, Consumer<AccountStore> pruneBindings) {
        return open(localConfigDir, ClientSettings.load(localConfigDir), pruneBindings);
    }

    public static AccountStore open(File localConfigDir, LocalConfig local, Consumer<AccountStore> pruneBindings) {
        File configDir = local.isUseOsConfigDir() ? OsConfigDir.resolve() : localConfigDir;
        return new AccountStore(dataDirectory(configDir, local), configDir, pruneBindings);
    }

    public static File dataDirectory(File configDir, LocalConfig local) {
        return local != null && local.isUseOsConfigDir() ? configDir : new File(configDir, "client");
    }

    public AccountStore(File dataDir, File configDir, Consumer<AccountStore> pruneBindings) {
        this.dataDir = dataDir;
        this.pruneBindings = pruneBindings;
        this.configDir = configDir;
        database = new ClientDatabase(new File(dataDir, "accounts.db"));
        try {
            database.initialize();
            providers = new SqliteClientProviderDAO(database);
            accounts = new SqliteClientAccountDAO(database);
            http = new YggdrasilHttpClient();
            registry = new ProviderRegistry(providers, http, configDir, this::refreshBindings);
            manager = new AccountManager(accounts, providers, http, registry, this::refreshBindings);
            registry.ensureDefaultProviders();
            worlds = new WorldAccountResolver(manager, dataDir);
        } catch (RuntimeException | Error failure) {
            database.close();
            throw failure;
        }
    }

    /** Keep startup checks opt-in for tools that only inspect the local database. */
    public synchronized void start() {
        if (closed) throw new IllegalStateException("Account store is closed");
        if (started) return;
        started = true;
        manager.startBackgroundRefresh();
        refreshBindings();
    }

    /** Recheck on opening Multiplayer too. Another game instance may share the same database. */
    public void refreshBindings() {
        try {
            pruneBindings.accept(this);
        } catch (RuntimeException failure) {
            // Cleanup can be retried without repeating an already successful deletion.
            WawelCore.LOG.warn("Could not clear missing account bindings", failure);
        }
    }

    /** Expired sessions and absent launcher profiles are still saved choices. */
    public Set<Long> savedAccountIds() {
        return accounts.listIds();
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        try {
            manager.shutdown();
        } finally {
            database.close();
        }
    }
}
