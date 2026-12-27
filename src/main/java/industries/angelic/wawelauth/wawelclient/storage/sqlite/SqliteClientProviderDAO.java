package industries.angelic.wawelauth.wawelclient.storage.sqlite;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxyType;
import industries.angelic.wawelauth.wawelclient.data.ProviderType;
import industries.angelic.wawelauth.wawelclient.storage.ClientProviderDAO;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.EnumUtil;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase.SqlBinder;

public class SqliteClientProviderDAO implements ClientProviderDAO {

    private final SqliteDatabase db;

    public SqliteClientProviderDAO(SqliteDatabase db) {
        this.db = db;
    }

    private ClientProvider mapRow(ResultSet rs) throws SQLException {
        ClientProvider p = new ClientProvider();
        p.setName(rs.getString("name"));
        p.setType(EnumUtil.parseOrDefault(ProviderType.class, rs.getString("type"), ProviderType.CUSTOM));
        p.setApiRoot(rs.getString("api_root"));
        p.setAuthServerUrl(rs.getString("auth_server_url"));
        p.setSessionServerUrl(rs.getString("session_server_url"));
        p.setServicesUrl(rs.getString("services_url"));
        p.setSkinDomains(rs.getString("skin_domains"));
        p.setPublicKeyBase64(rs.getString("public_key"));
        p.setPublicKeyFingerprint(rs.getString("public_key_fingerprint"));
        p.setCreatedAt(rs.getLong("created_at"));
        p.setManualEntry(rs.getInt("manual_added") != 0);
        p.setProxyEnabled(rs.getInt("proxy_enabled") != 0);
        p.setProxyType(
            EnumUtil.parseOrDefault(ProviderProxyType.class, rs.getString("proxy_type"), ProviderProxyType.HTTP));
        p.setProxyHost(rs.getString("proxy_host"));
        int proxyPort = rs.getInt("proxy_port");
        p.setProxyPort(rs.wasNull() ? null : Integer.valueOf(proxyPort));
        p.setProxyUsername(rs.getString("proxy_username"));
        p.setProxyPassword(rs.getString("proxy_password"));
        return p;
    }

    @Override
    public ClientProvider findByName(String name) {
        return db.queryOne("SELECT * FROM providers WHERE name = ?", ps -> ps.setString(1, name), this::mapRow);
    }

    @Override
    public List<ClientProvider> listAll() {
        return db.queryList("SELECT * FROM providers ORDER BY created_at", SqlBinder.NONE, this::mapRow);
    }

    private static void bindProvider(PreparedStatement ps, ClientProvider p) throws SQLException {
        ps.setString(
            1,
            p.getType()
                .name());
        ps.setString(2, p.getApiRoot());
        ps.setString(3, p.getAuthServerUrl());
        ps.setString(4, p.getSessionServerUrl());
        ps.setString(5, p.getServicesUrl());
        ps.setString(6, p.getSkinDomains());
        ps.setString(7, p.getPublicKeyBase64());
        ps.setString(8, p.getPublicKeyFingerprint());
        ps.setLong(9, p.getCreatedAt());
        ps.setInt(10, p.isManualEntry() ? 1 : 0);
        ps.setInt(11, p.isProxyEnabled() ? 1 : 0);
        ps.setString(
            12,
            p.getProxyType()
                .name());
        ps.setString(13, p.getProxyHost());
        if (p.getProxyPort() != null) {
            ps.setInt(
                14,
                p.getProxyPort()
                    .intValue());
        } else {
            ps.setNull(14, java.sql.Types.INTEGER);
        }
        ps.setString(15, p.getProxyUsername());
        ps.setString(16, p.getProxyPassword());
        ps.setString(17, p.getName());
    }

    @Override
    public void create(ClientProvider p) {
        db.executeUpdate(
            "INSERT INTO providers (type, api_root, auth_server_url, session_server_url, "
                + "services_url, skin_domains, public_key, public_key_fingerprint, created_at, manual_added, "
                + "proxy_enabled, proxy_type, proxy_host, proxy_port, proxy_username, proxy_password, name) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            ps -> bindProvider(ps, p));
    }

    @Override
    public void update(ClientProvider p) {
        db.executeUpdate(
            "UPDATE providers SET type = ?, api_root = ?, auth_server_url = ?, session_server_url = ?, "
                + "services_url = ?, skin_domains = ?, public_key = ?, public_key_fingerprint = ?, "
                + "created_at = ?, manual_added = ?, proxy_enabled = ?, proxy_type = ?, proxy_host = ?, "
                + "proxy_port = ?, proxy_username = ?, proxy_password = ? WHERE name = ?",
            ps -> bindProvider(ps, p));
    }

    @Override
    public void rename(String oldName, String newName) {
        if (oldName == null || newName == null) {
            throw new IllegalArgumentException("Provider names must not be null");
        }
        if (oldName.equals(newName)) {
            return;
        }

        db.runInTransaction(() -> {
            ClientProvider old = findByName(oldName);
            if (old == null) {
                throw new IllegalArgumentException("Provider not found: " + oldName);
            }
            if (findByName(newName) != null) {
                throw new IllegalArgumentException("Provider name already taken: " + newName);
            }

            int inserted = db.executeUpdate(
                "INSERT INTO providers (name, type, api_root, auth_server_url, session_server_url, "
                    + "services_url, skin_domains, public_key, public_key_fingerprint, created_at, manual_added, "
                    + "proxy_enabled, proxy_type, proxy_host, proxy_port, proxy_username, proxy_password) "
                    + "SELECT ?, type, api_root, auth_server_url, session_server_url, "
                    + "services_url, skin_domains, public_key, public_key_fingerprint, created_at, manual_added, "
                    + "proxy_enabled, proxy_type, proxy_host, proxy_port, proxy_username, proxy_password "
                    + "FROM providers WHERE name = ?",
                ps -> {
                    ps.setString(1, newName);
                    ps.setString(2, oldName);
                });
            if (inserted == 0) {
                throw new RuntimeException("Failed to create renamed provider row for: " + oldName);
            }

            db.executeUpdate("UPDATE accounts SET provider_name = ? WHERE provider_name = ?", ps -> {
                ps.setString(1, newName);
                ps.setString(2, oldName);
            });

            if (deleteProvider(oldName) == 0) {
                throw new RuntimeException("Failed to delete old provider row for: " + oldName);
            }
        });
    }

    private int deleteProvider(String name) {
        return db.executeUpdate("DELETE FROM providers WHERE name = ?", ps -> ps.setString(1, name));
    }

    @Override
    public void delete(String name) {
        deleteProvider(name);
    }

    @Override
    public long count() {
        return db.queryOne("SELECT COUNT(*) FROM providers", SqlBinder.NONE, rs -> rs.getLong(1));
    }
}
