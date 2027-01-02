package net.cit2ai.avatar;

import net.cit2ai.storage.DatabasePool;
import net.cit2ai.storage.Sql;
import net.cit2ai.storage.SqlDialect;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Optional;

public final class AvatarInventoryStore implements InventoryBlobStore {
    private static final String ROW_ID = "default";

    private final DatabasePool pool;

    public AvatarInventoryStore(DatabasePool pool) {
        this.pool = pool;
    }

    public void save(AvatarInventoryCodec.Snapshot snapshot) {
        SqlDialect dialect = pool.dialect();
        String table = pool.tables().avatarInventory();
        String sql = dialect == SqlDialect.MYSQL
                ? "INSERT INTO " + table + " (id, contents, updated_at) VALUES (?, ?, ?) "
                + "ON DUPLICATE KEY UPDATE contents = VALUES(contents), updated_at = VALUES(updated_at)"
                : "INSERT INTO " + table + " (id, contents, updated_at) VALUES (?, ?, ?) "
                + "ON CONFLICT(id) DO UPDATE SET contents = excluded.contents, updated_at = excluded.updated_at";
        byte[] encoded = AvatarInventoryCodec.encode(snapshot);
        Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setString(1, ROW_ID);
                statement.setBytes(2, encoded);
                statement.setLong(3, System.currentTimeMillis());
                statement.executeUpdate();
            }
            return null;
        });
    }

    public Optional<AvatarInventoryCodec.Snapshot> load() {
        String table = pool.tables().avatarInventory();
        return Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT contents FROM " + table + " WHERE id = ?")) {
                statement.setString(1, ROW_ID);
                try (ResultSet result = statement.executeQuery()) {
                    if (!result.next()) {
                        return Optional.empty();
                    }
                    byte[] contents = result.getBytes("contents");
                    return Optional.of(AvatarInventoryCodec.decode(contents));
                }
            }
        });
    }
}
