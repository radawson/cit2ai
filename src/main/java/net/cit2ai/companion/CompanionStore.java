package net.cit2ai.companion;

import net.cit2ai.storage.DatabasePool;
import net.cit2ai.storage.Sql;
import net.cit2ai.storage.SqlDialect;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class CompanionStore {
    private final DatabasePool pool;

    public CompanionStore(DatabasePool pool) {
        this.pool = pool;
    }

    public void save(CompanionRecord record) {
        SqlDialect dialect = pool.dialect();
        String table = pool.tables().companionState();
        String sql = dialect == SqlDialect.MYSQL
                ? "INSERT INTO " + table + " (companion_id, owner_uuid, npc_uuid, npc_id, name, world, x, y, z, yaw, pitch, spawned, parked, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE owner_uuid = VALUES(owner_uuid), "
                + "npc_uuid = VALUES(npc_uuid), npc_id = VALUES(npc_id), name = VALUES(name), world = VALUES(world), "
                + "x = VALUES(x), y = VALUES(y), z = VALUES(z), yaw = VALUES(yaw), pitch = VALUES(pitch), "
                + "spawned = VALUES(spawned), parked = VALUES(parked), updated_at = VALUES(updated_at)"
                : "INSERT INTO " + table + " (companion_id, owner_uuid, npc_uuid, npc_id, name, world, x, y, z, yaw, pitch, spawned, parked, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT(companion_id) DO UPDATE SET owner_uuid = excluded.owner_uuid, "
                + "npc_uuid = excluded.npc_uuid, npc_id = excluded.npc_id, name = excluded.name, world = excluded.world, "
                + "x = excluded.x, y = excluded.y, z = excluded.z, yaw = excluded.yaw, pitch = excluded.pitch, "
                + "spawned = excluded.spawned, parked = excluded.parked, updated_at = excluded.updated_at";
        Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setString(1, record.companionId().toString());
                statement.setString(2, record.ownerId().toString());
                statement.setString(3, record.npcId() == null ? "" : record.npcId().toString());
                statement.setInt(4, record.npcNumericId());
                statement.setString(5, record.name());
                statement.setString(6, record.world());
                statement.setDouble(7, record.x());
                statement.setDouble(8, record.y());
                statement.setDouble(9, record.z());
                statement.setFloat(10, record.yaw());
                statement.setFloat(11, record.pitch());
                statement.setInt(12, record.spawned() ? 1 : 0);
                statement.setInt(13, record.parked() ? 1 : 0);
                statement.setLong(14, record.updatedAt());
                statement.executeUpdate();
            }
            return null;
        });
    }

    public Optional<CompanionRecord> load(UUID companionId) {
        String table = pool.tables().companionState();
        return Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT companion_id, owner_uuid, npc_uuid, npc_id, name, world, x, y, z, yaw, pitch, spawned, parked, updated_at FROM "
                            + table + " WHERE companion_id = ?")) {
                statement.setString(1, companionId.toString());
                try (ResultSet result = statement.executeQuery()) {
                    if (!result.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(read(result));
                }
            }
        });
    }

    public List<CompanionRecord> loadByOwner(UUID ownerId) {
        String table = pool.tables().companionState();
        return Sql.withConnection(pool, connection -> {
            List<CompanionRecord> records = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT companion_id, owner_uuid, npc_uuid, npc_id, name, world, x, y, z, yaw, pitch, spawned, parked, updated_at FROM "
                            + table + " WHERE owner_uuid = ? ORDER BY updated_at")) {
                statement.setString(1, ownerId.toString());
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        records.add(read(result));
                    }
                }
            }
            return records;
        });
    }

    public List<CompanionRecord> loadAll() {
        String table = pool.tables().companionState();
        return Sql.withConnection(pool, connection -> {
            List<CompanionRecord> records = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT companion_id, owner_uuid, npc_uuid, npc_id, name, world, x, y, z, yaw, pitch, spawned, parked, updated_at FROM "
                            + table + " ORDER BY name")) {
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        records.add(read(result));
                    }
                }
            }
            return records;
        });
    }

    public void delete(UUID companionId) {
        String table = pool.tables().companionState();
        Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "DELETE FROM " + table + " WHERE companion_id = ?")) {
                statement.setString(1, companionId.toString());
                statement.executeUpdate();
            }
            return null;
        });
    }

    public void deleteByOwner(UUID ownerId) {
        String table = pool.tables().companionState();
        Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "DELETE FROM " + table + " WHERE owner_uuid = ?")) {
                statement.setString(1, ownerId.toString());
                statement.executeUpdate();
            }
            return null;
        });
    }

    private static CompanionRecord read(ResultSet result) throws java.sql.SQLException {
        String npc = result.getString("npc_uuid");
        UUID npcId = npc == null || npc.isBlank() ? null : UUID.fromString(npc);
        return new CompanionRecord(
                UUID.fromString(result.getString("companion_id")),
                UUID.fromString(result.getString("owner_uuid")),
                npcId,
                result.getInt("npc_id"),
                result.getString("name"),
                result.getString("world"),
                result.getDouble("x"),
                result.getDouble("y"),
                result.getDouble("z"),
                result.getFloat("yaw"),
                result.getFloat("pitch"),
                result.getInt("spawned") != 0,
                result.getInt("parked") != 0,
                result.getLong("updated_at")
        );
    }
}
