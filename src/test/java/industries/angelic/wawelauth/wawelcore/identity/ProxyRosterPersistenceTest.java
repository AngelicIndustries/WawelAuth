package industries.angelic.wawelauth.wawelcore.identity;

import java.util.UUID;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteServerNames;

public class ProxyRosterPersistenceTest {

    @Rule
    public final TemporaryFolder directory = new TemporaryFolder();
    private final UUID jack = UUID.randomUUID();
    private SqliteDatabase db;
    private ServerNames names;

    @Before
    public void open() {
        db = new SqliteDatabase(new java.io.File(directory.getRoot(), "names.db"));
        db.initialize();
        names = new ServerNames(new SqliteServerNames(db));
    }

    @After
    public void close() {
        db.close();
    }

    @Test
    public void proxyRestartKeepsAssignmentsButForgetsLiveConnections() {
        ProxyRoster<Object> proxy = new ProxyRoster<>(names);
        Object a = new Object();
        Object b = new Object();
        UUID other = UUID.randomUUID();
        proxy.reserve(a, jack, "local", "Jack", null);
        proxy.connected(a, "lobby");
        proxy.reserve(b, other, "south", "Jack", "https://example.org/sessionserver");
        proxy.connected(b, "lobby");
        proxy.connected(b, "game");
        db.close();
        open();

        ProxyRoster<Object> restarted = new ProxyRoster<>(names);
        Assert.assertTrue(
            restarted.providersFor(b)
                .isEmpty());
        Object retry = new Object();
        restarted.reserve(retry, other, "south", "Renamed", "https://example.org/sessionserver");
        Assert.assertEquals("Jack_2", restarted.connected(retry, "game").name);
        Assert.assertEquals(jack, names.find("Jack").id);
        Assert.assertEquals("Renamed", names.find(other).original);
    }
}
