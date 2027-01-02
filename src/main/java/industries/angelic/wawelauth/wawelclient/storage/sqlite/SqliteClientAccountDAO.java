package industries.angelic.wawelauth.wawelclient.storage.sqlite;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.storage.ClientAccountDAO;
import industries.angelic.wawelauth.wawelcore.data.SkinModel;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.EnumUtil;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase.SqlBinder;

public class SqliteClientAccountDAO implements ClientAccountDAO {

    private final SqliteDatabase db;
    private final AtomicLong writes = new AtomicLong();

    public SqliteClientAccountDAO(SqliteDatabase db) {
        this.db = db;
    }

    private ClientAccount mapRow(ResultSet rs) throws SQLException {
        ClientAccount a = new ClientAccount();
        a.setId(rs.getLong("id"));
        a.setProviderName(rs.getString("provider_name"));
        a.setUserUuid(rs.getString("user_uuid"));
        String profileUuid = rs.getString("profile_uuid");
        if (profileUuid != null) {
            a.setProfileUuid(UUID.fromString(profileUuid));
        }
        a.setProfileName(rs.getString("profile_name"));
        a.setAccessToken(rs.getString("access_token"));
        a.setRefreshToken(rs.getString("refresh_token"));
        a.setClientToken(rs.getString("client_token"));
        a.setUserPropertiesJson(rs.getString("user_properties"));
        a.setStatus(EnumUtil.parseOrDefault(AccountStatus.class, rs.getString("status"), AccountStatus.EXPIRED));
        a.setLastError(rs.getString("last_error"));
        a.setLastErrorAt(rs.getLong("last_error_at"));
        a.setLastRefreshAttemptAt(rs.getLong("last_refresh_attempt_at"));
        a.setConsecutiveFailures(rs.getInt("consecutive_failures"));
        a.setCreatedAt(rs.getLong("created_at"));
        a.setLastValidatedAt(rs.getLong("last_validated_at"));
        a.setTokenIssuedAt(rs.getLong("token_issued_at"));
        a.setLocalSkinPath(rs.getString("local_skin_path"));
        a.setLocalSkinModel(EnumUtil.parseOrDefault(SkinModel.class, rs.getString("local_skin_model"), null));
        a.setLocalCapePath(rs.getString("local_cape_path"));
        return a;
    }

    @Override
    public ClientAccount findById(long id) {
        return db.queryOne("SELECT * FROM accounts WHERE id = ?", ps -> ps.setLong(1, id), this::mapRow);
    }

    @Override
    public ClientAccount findByProviderAndUser(String providerName, String userUuid) {
        return db.queryOne("SELECT * FROM accounts WHERE provider_name = ? AND user_uuid = ?", ps -> {
            ps.setString(1, providerName);
            ps.setString(2, userUuid);
        }, this::mapRow);
    }

    @Override
    public ClientAccount findByProviderAndProfile(String providerName, UUID profileUuid) {
        return db.queryOne("SELECT * FROM accounts WHERE provider_name = ? AND profile_uuid = ?", ps -> {
            ps.setString(1, providerName);
            ps.setString(2, profileUuid.toString());
        }, this::mapRow);
    }

    @Override
    public ClientAccount findUnboundByProviderAndUser(String providerName, String userUuid) {
        return db.queryOne(
            "SELECT * FROM accounts WHERE provider_name = ? AND user_uuid = ? AND profile_uuid IS NULL",
            ps -> {
                ps.setString(1, providerName);
                ps.setString(2, userUuid);
            },
            this::mapRow);
    }

    @Override
    public List<ClientAccount> findByProvider(String providerName) {
        return db.queryList(
            "SELECT * FROM accounts WHERE provider_name = ? ORDER BY last_validated_at DESC",
            ps -> ps.setString(1, providerName),
            this::mapRow);
    }

    @Override
    public List<ClientAccount> listAll() {
        return db.queryList("SELECT * FROM accounts ORDER BY last_validated_at DESC", SqlBinder.NONE, this::mapRow);
    }

    /** Binding cleanup needs no session data or profile decoding. */
    public Set<Long> listIds() {
        return new HashSet<>(db.queryList("SELECT id FROM accounts", SqlBinder.NONE, row -> row.getLong(1)));
    }

    private static void bindAccount(PreparedStatement ps, ClientAccount a) throws SQLException {
        ps.setString(1, a.getProviderName());
        ps.setString(2, a.getUserUuid());
        ps.setString(
            3,
            a.getProfileUuid() != null ? a.getProfileUuid()
                .toString() : null);
        ps.setString(4, a.getProfileName());
        ps.setString(5, a.getAccessToken());
        ps.setString(6, a.getRefreshToken());
        ps.setString(7, a.getClientToken());
        ps.setString(8, a.getUserPropertiesJson());
        ps.setString(
            9,
            a.getStatus()
                .name());
        ps.setString(10, a.getLastError());
        ps.setLong(11, a.getLastErrorAt());
        ps.setLong(12, a.getLastRefreshAttemptAt());
        ps.setInt(13, a.getConsecutiveFailures());
        ps.setLong(14, a.getCreatedAt());
        ps.setLong(15, a.getLastValidatedAt());
        ps.setLong(16, a.getTokenIssuedAt());
        ps.setString(17, a.getLocalSkinPath());
        ps.setString(
            18,
            a.getLocalSkinModel() != null ? a.getLocalSkinModel()
                .name() : null);
        ps.setString(19, a.getLocalCapePath());
    }

    @Override
    public long create(ClientAccount a) {
        long id = db.query(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO accounts (provider_name, user_uuid, profile_uuid, profile_name, "
                    + "access_token, refresh_token, client_token, user_properties, "
                    + "status, last_error, last_error_at, last_refresh_attempt_at, consecutive_failures, "
                    + "created_at, last_validated_at, token_issued_at, local_skin_path, local_skin_model, local_cape_path) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS)) {
                bindAccount(ps, a);
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next()) return keys.getLong(1);
                    throw new RuntimeException("No generated key returned for account insert");
                }
            }
        });
        writes.incrementAndGet();
        return id;
    }

    @Override
    public void update(ClientAccount a) {
        int rows = db.executeUpdate(
            "UPDATE accounts SET provider_name = ?, user_uuid = ?, profile_uuid = ?, profile_name = ?, "
                + "access_token = ?, refresh_token = ?, client_token = ?, user_properties = ?, status = ?, last_error = ?, last_error_at = ?, "
                + "last_refresh_attempt_at = ?, consecutive_failures = ?, created_at = ?, "
                + "last_validated_at = ?, token_issued_at = ?, local_skin_path = ?, local_skin_model = ?, local_cape_path = ? WHERE id = ?",
            ps -> {
                bindAccount(ps, a);
                ps.setLong(20, a.getId());
            });
        if (rows == 0) throw new RuntimeException("Account not found: " + a.getId());
        writes.incrementAndGet();
    }

    /** A second client may have signed in since the launcher read this row. */
    public boolean renameLauncherProfile(ClientAccount saved, String name) {
        int rows = db.executeUpdate(
            "UPDATE accounts SET profile_name = ? WHERE id = ? AND provider_name = ? AND profile_uuid = ? "
                + "AND access_token = '' AND COALESCE(refresh_token, '') = '' AND COALESCE(client_token, '') = ''",
            ps -> {
                ps.setString(1, name);
                ps.setLong(2, saved.getId());
                ps.setString(3, saved.getProviderName());
                ps.setString(
                    4,
                    saved.getProfileUuid()
                        .toString());
            });
        if (rows == 0) return false;
        writes.incrementAndGet();
        return true;
    }

    @Override
    public void delete(long id) {
        db.executeUpdate("DELETE FROM accounts WHERE id = ?", ps -> ps.setLong(1, id));
        writes.incrementAndGet();
    }

    @Override
    public void deleteByProvider(String providerName) {
        db.executeUpdate("DELETE FROM accounts WHERE provider_name = ?", ps -> ps.setString(1, providerName));
        writes.incrementAndGet();
    }

    @Override
    public long writes() {
        return writes.get();
    }

    @Override
    public long count() {
        return db.queryOne("SELECT COUNT(*) FROM accounts", SqlBinder.NONE, rs -> rs.getLong(1));
    }
}
