package industries.angelic.wawelauth.wawelcore.storage.sqlite;

import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import industries.angelic.wawelauth.wawelcore.identity.ServerNames;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames.Entry;

public final class SqliteServerNames implements ServerNames.Store {

    private final SqliteDatabase db;

    public SqliteServerNames(SqliteDatabase db) {
        this.db = db;
    }

    @Override
    public Iterable<Entry> load() {
        return db.queryList(
            "SELECT profile_uuid, issuer, original, name FROM server_names",
            ps -> {},
            rs -> new Entry(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getString(3), rs.getString(4)));
    }

    @Override
    public Map<String, String> holds() {
        Map<String, String> result = new TreeMap<>();
        db.execute(conn -> {
            try (java.sql.Statement query = conn.createStatement();
                java.sql.ResultSet rows = query.executeQuery("SELECT name, source FROM server_name_holds")) {
                while (rows.next()) result.put(rows.getString(1), rows.getString(2));
            }
        });
        return result;
    }

    /** Called only inside the reviewed import transaction. */
    public void replaceHolds(Map<String, String> holds) {
        db.executeUpdate("DELETE FROM server_name_holds", ps -> {});
        holds.forEach(
            (name, source) -> db.executeUpdate("INSERT INTO server_name_holds(name, source) VALUES (?, ?)", ps -> {
                ps.setString(1, name);
                ps.setString(2, source);
            }));
    }

    @Override
    public void save(Entry entry, boolean firstAdmission) {
        // Crucible loads an older SQLite which predates UPSERT. Never replace another player's row.
        String sql = firstAdmission
            ? "INSERT INTO server_names(original, profile_uuid, issuer, name) VALUES (?, ?, ?, ?)"
            : "UPDATE server_names SET original = ? WHERE profile_uuid = ? AND issuer = ? AND name = ?";
        int rows = db.executeUpdate(sql, ps -> {
            ps.setString(1, entry.original);
            ps.setString(2, entry.id.toString());
            ps.setString(3, entry.issuer);
            ps.setString(4, entry.name);
        });
        if (rows != 1) throw new IllegalStateException("Conflicting server name assignment");
    }
}
