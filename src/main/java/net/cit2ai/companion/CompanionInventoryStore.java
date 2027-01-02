package net.cit2ai.companion;

import net.cit2ai.avatar.AvatarInventoryCodec;
import net.cit2ai.avatar.InventoryBlobStore;
import net.cit2ai.storage.DatabasePool;
import net.cit2ai.storage.Sql;
import net.cit2ai.storage.SqlDialect;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Optional;
import java.util.UUID;

public final class CompanionInventoryStore implements InventoryBlobStore {
    private final DatabasePool pool;
    private final UUID companionId;

    public CompanionInventoryStore(DatabasePool pool, UUID companionId) {
        this.pool = pool;
        this.companionId = companionId;
    }

    @Override
    public void save(AvatarInventoryCodec.Snapshot snapshot) {
        SqlDialect dialect = pool.dialect();
        String table = pool.tables().companionInventory();
        String sql = dialect == SqlDialect.MYSQL
                ? "INSERT INTO " + table + " (companion_id, contents, updated_at) VALUES (?, ?, ?) "
                + "ON DUPLICATE KEY UPDATE contents = VALUES(contents), updated_at = VALUES(updated_at)"
                : "INSERT INTO " + table + " (companion_id, contents, updated_at) VALUES (?, ?, ?) "
                + "ON CONFLICT(companion_id) DO UPDATE SET contents = excluded.contents, updated_at = excluded.updated_at";
        byte[] encoded = AvatarInventoryCodec.encode(snapshot);
        Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setString(1, companionId.toString());
                statement.setBytes(2, encoded);
                statement.setLong(3, System.currentTimeMillis());
                statement.executeUpdate();
            }
            return null;
        });
    }

    @Override
    public Optional<AvatarInventoryCodec.Snapshot> load() {
        String table = pool.tables().companionInventory();
        return Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT contents FROM " + table + " WHERE companion_id = ?")) {
                statement.setString(1, companionId.toString());
                try (ResultSet result = statement.executeQuery()) {
                    if (!result.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(AvatarInventoryCodec.decode(result.getBytes("contents")));
                }
            }
        });
    }

    public void delete() {
        String table = pool.tables().companionInventory();
        Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "DELETE FROM " + table + " WHERE companion_id = ?")) {
                statement.setString(1, companionId.toString());
                statement.executeUpdate();
            }
            return null;
        });
    }
}
