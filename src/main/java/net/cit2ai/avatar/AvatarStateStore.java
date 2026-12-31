package net.cit2ai.avatar;

import net.cit2ai.storage.DatabasePool;
import net.cit2ai.storage.Sql;
import net.cit2ai.storage.SqlDialect;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Optional;
import java.util.UUID;

public final class AvatarStateStore {
    private static final String ROW_ID = "default";

    private final DatabasePool pool;

    public AvatarStateStore(DatabasePool pool) {
        this.pool = pool;
    }

    public void save(AvatarState state) {
        SqlDialect dialect = pool.dialect();
        String table = pool.tables().avatarState();
        String sql = dialect == SqlDialect.MYSQL
                ? "INSERT INTO " + table + " (id, npc_uuid, npc_id, name, world, x, y, z, yaw, pitch, flying, spawned, "
                + "updated_at, companion, companion_uuid, companion_name, skin_kind, skin_name, skin_texture, skin_signature) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE npc_uuid = VALUES(npc_uuid), "
                + "npc_id = VALUES(npc_id), name = VALUES(name), world = VALUES(world), x = VALUES(x), y = VALUES(y), "
                + "z = VALUES(z), yaw = VALUES(yaw), pitch = VALUES(pitch), flying = VALUES(flying), spawned = VALUES(spawned), "
                + "updated_at = VALUES(updated_at), companion = VALUES(companion), companion_uuid = VALUES(companion_uuid), "
                + "companion_name = VALUES(companion_name), skin_kind = VALUES(skin_kind), skin_name = VALUES(skin_name), "
                + "skin_texture = VALUES(skin_texture), skin_signature = VALUES(skin_signature)"
                : "INSERT INTO " + table + " (id, npc_uuid, npc_id, name, world, x, y, z, yaw, pitch, flying, spawned, "
                + "updated_at, companion, companion_uuid, companion_name, skin_kind, skin_name, skin_texture, skin_signature) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT(id) DO UPDATE SET npc_uuid = excluded.npc_uuid, "
                + "npc_id = excluded.npc_id, name = excluded.name, world = excluded.world, x = excluded.x, y = excluded.y, "
                + "z = excluded.z, yaw = excluded.yaw, pitch = excluded.pitch, flying = excluded.flying, spawned = excluded.spawned, "
                + "updated_at = excluded.updated_at, companion = excluded.companion, companion_uuid = excluded.companion_uuid, "
                + "companion_name = excluded.companion_name, skin_kind = excluded.skin_kind, skin_name = excluded.skin_name, "
                + "skin_texture = excluded.skin_texture, skin_signature = excluded.skin_signature";
        Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                AvatarSkin skin = state.skin() == null ? AvatarSkin.defaults() : state.skin();
                statement.setString(1, ROW_ID);
                statement.setString(2, state.npcId() == null ? "" : state.npcId().toString());
                statement.setInt(3, state.npcNumericId());
                statement.setString(4, state.name());
                statement.setString(5, state.world());
                statement.setDouble(6, state.x());
                statement.setDouble(7, state.y());
                statement.setDouble(8, state.z());
                statement.setFloat(9, state.yaw());
                statement.setFloat(10, state.pitch());
                statement.setInt(11, state.flying() ? 1 : 0);
                statement.setInt(12, state.spawned() ? 1 : 0);
                statement.setLong(13, state.updatedAt());
                statement.setInt(14, state.companion() ? 1 : 0);
                statement.setString(15, state.companionId() == null ? "" : state.companionId().toString());
                statement.setString(16, state.companionName() == null ? "" : state.companionName());
                statement.setString(17, skin.persistKind());
                statement.setString(18, skin.playerName());
                statement.setString(19, skin.texture());
                statement.setString(20, skin.signature());
                statement.executeUpdate();
            }
            return null;
        });
    }

    public Optional<AvatarState> load() {
        String table = pool.tables().avatarState();
        return Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT npc_uuid, npc_id, name, world, x, y, z, yaw, pitch, flying, spawned, updated_at, "
                            + "companion, companion_uuid, companion_name, skin_kind, skin_name, skin_texture, skin_signature FROM "
                            + table + " WHERE id = ?")) {
                statement.setString(1, ROW_ID);
                try (ResultSet result = statement.executeQuery()) {
                    if (!result.next()) {
                        return Optional.empty();
                    }
                    String uuid = result.getString("npc_uuid");
                    UUID npcId = uuid == null || uuid.isBlank() ? null : UUID.fromString(uuid);
                    String companionUuid = result.getString("companion_uuid");
                    UUID companionId = companionUuid == null || companionUuid.isBlank()
                            ? null
                            : UUID.fromString(companionUuid);
                    return Optional.of(new AvatarState(
                            npcId,
                            result.getInt("npc_id"),
                            result.getString("name"),
                            result.getString("world"),
                            result.getDouble("x"),
                            result.getDouble("y"),
                            result.getDouble("z"),
                            result.getFloat("yaw"),
                            result.getFloat("pitch"),
                            result.getInt("flying") != 0,
                            result.getInt("spawned") != 0,
                            result.getLong("updated_at"),
                            result.getInt("companion") != 0,
                            companionId,
                            result.getString("companion_name"),
                            AvatarSkin.fromPersisted(
                                    result.getString("skin_kind"),
                                    result.getString("skin_name"),
                                    result.getString("skin_texture"),
                                    result.getString("skin_signature")
                            )
                    ));
                }
            }
        });
    }
}
