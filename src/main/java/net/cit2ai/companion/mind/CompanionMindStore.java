package net.cit2ai.companion.mind;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import net.cit2ai.api.ChatTurn;
import net.cit2ai.memory.EmbeddingCodec;
import net.cit2ai.storage.DatabasePool;
import net.cit2ai.storage.Sql;
import net.cit2ai.storage.SqlDialect;

import java.lang.reflect.Type;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class CompanionMindStore {
    private static final Gson GSON = new Gson();
    private static final Type TRAIT_MAP = new TypeToken<Map<String, Double>>() { }.getType();

    private final DatabasePool pool;

    public CompanionMindStore(DatabasePool pool) {
        this.pool = pool;
    }

    public void appendTurn(UUID companionId, UUID playerId, String role, String content, int maxTurns) {
        if (content == null || content.isBlank()) {
            return;
        }
        String table = pool.tables().companionTurns();
        Sql.inTransaction(pool, connection -> {
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO " + table + " (companion_id, player_uuid, role, content, created_at) VALUES (?, ?, ?, ?, ?)"
            )) {
                insert.setString(1, companionId.toString());
                insert.setString(2, playerId.toString());
                insert.setString(3, role == null ? "user" : role);
                insert.setString(4, content.trim());
                insert.setLong(5, System.currentTimeMillis());
                insert.executeUpdate();
            }
            trimTurns(connection, table, companionId, playerId, maxTurns);
        });
    }

    public List<ChatTurn> recentTurns(UUID companionId, UUID playerId, int maxTurns) {
        String table = pool.tables().companionTurns();
        return Sql.withConnection(pool, connection -> {
            List<ChatTurn> turns = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT id, companion_id, player_uuid, role, content, created_at FROM " + table
                            + " WHERE companion_id = ? AND player_uuid = ? ORDER BY id DESC LIMIT ?"
            )) {
                statement.setString(1, companionId.toString());
                statement.setString(2, playerId.toString());
                statement.setInt(3, Math.max(2, maxTurns));
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        turns.add(new ChatTurn(
                                result.getLong("id"),
                                companionId,
                                playerId,
                                result.getString("role"),
                                result.getString("content"),
                                Instant.ofEpochMilli(result.getLong("created_at"))
                        ));
                    }
                }
            }
            turns.sort((left, right) -> Long.compare(left.id(), right.id()));
            return List.copyOf(turns);
        });
    }

    public long insertEpisode(Episode episode) {
        String table = pool.tables().companionEpisodes();
        return Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO " + table
                            + " (companion_id, player_uuid, content, importance, embedding, created_at, last_accessed) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS
            )) {
                statement.setString(1, episode.companionId().toString());
                statement.setString(2, episode.playerId().toString());
                statement.setString(3, episode.content());
                statement.setDouble(4, episode.importance());
                statement.setBytes(5, EmbeddingCodec.encode(episode.embedding()));
                statement.setLong(6, episode.createdAt());
                statement.setLong(7, episode.lastAccessedAt());
                statement.executeUpdate();
                try (ResultSet keys = statement.getGeneratedKeys()) {
                    return keys.next() ? keys.getLong(1) : 0L;
                }
            }
        });
    }

    public void updateEpisode(Episode episode) {
        String table = pool.tables().companionEpisodes();
        Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE " + table
                            + " SET content = ?, importance = ?, embedding = ?, last_accessed = ? WHERE id = ?"
            )) {
                statement.setString(1, episode.content());
                statement.setDouble(2, episode.importance());
                statement.setBytes(3, EmbeddingCodec.encode(episode.embedding()));
                statement.setLong(4, episode.lastAccessedAt());
                statement.setLong(5, episode.id());
                statement.executeUpdate();
            }
            return null;
        });
    }

    public void touchEpisodes(List<Long> ids, long when) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        String table = pool.tables().companionEpisodes();
        Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE " + table + " SET last_accessed = ? WHERE id = ?"
            )) {
                for (Long id : ids) {
                    if (id == null) {
                        continue;
                    }
                    statement.setLong(1, when);
                    statement.setLong(2, id);
                    statement.addBatch();
                }
                statement.executeBatch();
            }
            return null;
        });
    }

    public List<Episode> listEpisodes(UUID companionId, UUID playerId) {
        String table = pool.tables().companionEpisodes();
        return Sql.withConnection(pool, connection -> {
            List<Episode> episodes = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT id, companion_id, player_uuid, content, importance, embedding, created_at, last_accessed FROM "
                            + table + " WHERE companion_id = ? AND player_uuid = ? ORDER BY id"
            )) {
                statement.setString(1, companionId.toString());
                statement.setString(2, playerId.toString());
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        episodes.add(readEpisode(result));
                    }
                }
            }
            return List.copyOf(episodes);
        });
    }

    public void deleteEpisodes(List<Long> ids) {
        deleteEpisodes(null, null, ids);
    }

    public void deleteEpisodes(UUID companionId, UUID playerId, List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        String table = pool.tables().companionEpisodes();
        String sql = companionId == null || playerId == null
                ? "DELETE FROM " + table + " WHERE id = ?"
                : "DELETE FROM " + table + " WHERE id = ? AND companion_id = ? AND player_uuid = ?";
        Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                for (Long id : ids) {
                    if (id == null) {
                        continue;
                    }
                    statement.setLong(1, id);
                    if (companionId != null && playerId != null) {
                        statement.setString(2, companionId.toString());
                        statement.setString(3, playerId.toString());
                    }
                    statement.addBatch();
                }
                statement.executeBatch();
            }
            return null;
        });
    }

    public void saveRelationship(RelationshipProfile profile) {
        SqlDialect dialect = pool.dialect();
        String table = pool.tables().companionRelationships();
        String sql = dialect == SqlDialect.MYSQL
                ? "INSERT INTO " + table + " (companion_id, player_uuid, summary, tone, trust, affinity, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE summary = VALUES(summary), tone = VALUES(tone), "
                + "trust = VALUES(trust), affinity = VALUES(affinity), updated_at = VALUES(updated_at)"
                : "INSERT INTO " + table + " (companion_id, player_uuid, summary, tone, trust, affinity, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT(companion_id, player_uuid) DO UPDATE SET summary = excluded.summary, "
                + "tone = excluded.tone, trust = excluded.trust, affinity = excluded.affinity, updated_at = excluded.updated_at";
        Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setString(1, profile.companionId().toString());
                statement.setString(2, profile.playerId().toString());
                statement.setString(3, profile.summary());
                statement.setString(4, profile.tone());
                statement.setDouble(5, profile.trust());
                statement.setDouble(6, profile.affinity());
                statement.setLong(7, profile.updatedAt());
                statement.executeUpdate();
            }
            return null;
        });
    }

    public Optional<RelationshipProfile> loadRelationship(UUID companionId, UUID playerId) {
        String table = pool.tables().companionRelationships();
        return Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT companion_id, player_uuid, summary, tone, trust, affinity, updated_at FROM "
                            + table + " WHERE companion_id = ? AND player_uuid = ?"
            )) {
                statement.setString(1, companionId.toString());
                statement.setString(2, playerId.toString());
                try (ResultSet result = statement.executeQuery()) {
                    if (!result.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(new RelationshipProfile(
                            companionId,
                            playerId,
                            result.getString("summary"),
                            result.getString("tone"),
                            result.getDouble("trust"),
                            result.getDouble("affinity"),
                            result.getLong("updated_at")
                    ));
                }
            }
        });
    }

    public void savePersonality(PersonalityState state) {
        SqlDialect dialect = pool.dialect();
        String table = pool.tables().companionPersonality();
        String sql = dialect == SqlDialect.MYSQL
                ? "INSERT INTO " + table + " (companion_id, traits, self_description, seeded_from, updated_at) "
                + "VALUES (?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE traits = VALUES(traits), "
                + "self_description = VALUES(self_description), seeded_from = VALUES(seeded_from), updated_at = VALUES(updated_at)"
                : "INSERT INTO " + table + " (companion_id, traits, self_description, seeded_from, updated_at) "
                + "VALUES (?, ?, ?, ?, ?) ON CONFLICT(companion_id) DO UPDATE SET traits = excluded.traits, "
                + "self_description = excluded.self_description, seeded_from = excluded.seeded_from, updated_at = excluded.updated_at";
        Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setString(1, state.companionId().toString());
                statement.setString(2, GSON.toJson(state.traits() == null ? Map.of() : state.traits().values()));
                statement.setString(3, state.selfDescription());
                statement.setString(4, state.seededFrom());
                statement.setLong(5, state.updatedAt());
                statement.executeUpdate();
            }
            return null;
        });
    }

    public Optional<PersonalityState> loadPersonality(UUID companionId, List<TraitSpec> specs, double maxStep) {
        String table = pool.tables().companionPersonality();
        return Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT companion_id, traits, self_description, seeded_from, updated_at FROM "
                            + table + " WHERE companion_id = ?"
            )) {
                statement.setString(1, companionId.toString());
                try (ResultSet result = statement.executeQuery()) {
                    if (!result.next()) {
                        return Optional.empty();
                    }
                    Map<String, Double> values = GSON.fromJson(result.getString("traits"), TRAIT_MAP);
                    TraitSet traits = new TraitSet(specs, values == null ? Map.of() : values, maxStep);
                    return Optional.of(new PersonalityState(
                            companionId,
                            traits,
                            result.getString("self_description"),
                            result.getString("seeded_from"),
                            result.getLong("updated_at")
                    ));
                }
            }
        });
    }

    public long enqueue(MindJob job) {
        String table = pool.tables().companionMindJobs();
        return Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO " + table
                            + " (companion_id, player_uuid, kind, payload, attempts, next_attempt_at, created_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS
            )) {
                statement.setString(1, job.companionId().toString());
                statement.setString(2, job.playerId() == null ? "" : job.playerId().toString());
                statement.setString(3, job.kind());
                statement.setString(4, job.payload());
                statement.setInt(5, job.attempts());
                statement.setLong(6, job.nextAttemptAt());
                statement.setLong(7, job.createdAt());
                statement.executeUpdate();
                try (ResultSet keys = statement.getGeneratedKeys()) {
                    return keys.next() ? keys.getLong(1) : 0L;
                }
            }
        });
    }

    public boolean claimJob(long id, long now, long leaseUntil) {
        String table = pool.tables().companionMindJobs();
        return Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE " + table + " SET next_attempt_at = ? WHERE id = ? AND next_attempt_at <= ?"
            )) {
                statement.setLong(1, leaseUntil);
                statement.setLong(2, id);
                statement.setLong(3, now);
                return statement.executeUpdate() == 1;
            }
        });
    }

    public boolean hasPendingJob(UUID companionId, UUID playerId, String kind) {
        String table = pool.tables().companionMindJobs();
        return Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT 1 FROM " + table + " WHERE companion_id = ? AND player_uuid = ? AND kind = ? LIMIT 1"
            )) {
                statement.setString(1, companionId.toString());
                statement.setString(2, playerId == null ? "" : playerId.toString());
                statement.setString(3, kind);
                try (ResultSet result = statement.executeQuery()) {
                    return result.next();
                }
            }
        });
    }

    public List<MindJob> dueJobs(long now, int limit) {
        String table = pool.tables().companionMindJobs();
        return Sql.withConnection(pool, connection -> {
            List<MindJob> jobs = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT id, companion_id, player_uuid, kind, payload, attempts, next_attempt_at, created_at FROM "
                            + table + " WHERE next_attempt_at <= ? ORDER BY id LIMIT ?"
            )) {
                statement.setLong(1, now);
                statement.setInt(2, Math.max(1, limit));
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        String player = result.getString("player_uuid");
                        jobs.add(new MindJob(
                                result.getLong("id"),
                                UUID.fromString(result.getString("companion_id")),
                                player == null || player.isBlank() ? null : UUID.fromString(player),
                                result.getString("kind"),
                                result.getString("payload"),
                                result.getInt("attempts"),
                                result.getLong("next_attempt_at"),
                                result.getLong("created_at")
                        ));
                    }
                }
            }
            return List.copyOf(jobs);
        });
    }

    public void markJobRetry(long id, int attempts, long nextAttemptAt) {
        String table = pool.tables().companionMindJobs();
        Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE " + table + " SET attempts = ?, next_attempt_at = ? WHERE id = ?"
            )) {
                statement.setInt(1, attempts);
                statement.setLong(2, nextAttemptAt);
                statement.setLong(3, id);
                statement.executeUpdate();
            }
            return null;
        });
    }

    public void deleteJob(long id) {
        String table = pool.tables().companionMindJobs();
        Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement("DELETE FROM " + table + " WHERE id = ?")) {
                statement.setLong(1, id);
                statement.executeUpdate();
            }
            return null;
        });
    }

    public List<UUID> playersFor(UUID companionId) {
        return Sql.withConnection(pool, connection -> {
            Map<UUID, Boolean> players = new LinkedHashMap<>();
            collectPlayers(connection, pool.tables().companionTurns(), companionId, players);
            collectPlayers(connection, pool.tables().companionEpisodes(), companionId, players);
            collectPlayers(connection, pool.tables().companionRelationships(), companionId, players);
            return List.copyOf(players.keySet());
        });
    }

    public void forgetPair(UUID companionId, UUID playerId) {
        Sql.inTransaction(pool, connection -> {
            deletePair(connection, pool.tables().companionTurns(), companionId, playerId);
            deletePair(connection, pool.tables().companionEpisodes(), companionId, playerId);
            deletePair(connection, pool.tables().companionRelationships(), companionId, playerId);
            try (PreparedStatement jobs = connection.prepareStatement(
                    "DELETE FROM " + pool.tables().companionMindJobs() + " WHERE companion_id = ? AND player_uuid = ?"
            )) {
                jobs.setString(1, companionId.toString());
                jobs.setString(2, playerId.toString());
                jobs.executeUpdate();
            }
        });
    }

    public void forgetCompanion(UUID companionId) {
        Sql.inTransaction(pool, connection -> {
            deleteCompanion(connection, pool.tables().companionTurns(), companionId);
            deleteCompanion(connection, pool.tables().companionEpisodes(), companionId);
            deleteCompanion(connection, pool.tables().companionRelationships(), companionId);
            deleteCompanion(connection, pool.tables().companionPersonality(), companionId);
            deleteCompanion(connection, pool.tables().companionMindJobs(), companionId);
        });
    }

    public void resetPersonality(UUID companionId) {
        Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "DELETE FROM " + pool.tables().companionPersonality() + " WHERE companion_id = ?"
            )) {
                statement.setString(1, companionId.toString());
                statement.executeUpdate();
            }
            return null;
        });
    }

    private static void trimTurns(
            java.sql.Connection connection,
            String table,
            UUID companionId,
            UUID playerId,
            int maxTurns
    ) throws java.sql.SQLException {
        List<Long> ids = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT id FROM " + table + " WHERE companion_id = ? AND player_uuid = ? ORDER BY id DESC"
        )) {
            statement.setString(1, companionId.toString());
            statement.setString(2, playerId.toString());
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    ids.add(result.getLong(1));
                }
            }
        }
        if (ids.size() <= maxTurns) {
            return;
        }
        try (PreparedStatement delete = connection.prepareStatement("DELETE FROM " + table + " WHERE id = ?")) {
            for (int i = maxTurns; i < ids.size(); i++) {
                delete.setLong(1, ids.get(i));
                delete.addBatch();
            }
            delete.executeBatch();
        }
    }

    private static Episode readEpisode(ResultSet result) throws java.sql.SQLException {
        return new Episode(
                result.getLong("id"),
                UUID.fromString(result.getString("companion_id")),
                UUID.fromString(result.getString("player_uuid")),
                result.getString("content"),
                result.getDouble("importance"),
                EmbeddingCodec.decode(result.getBytes("embedding")),
                result.getLong("created_at"),
                result.getLong("last_accessed"),
                0.0
        );
    }

    private static void collectPlayers(
            java.sql.Connection connection,
            String table,
            UUID companionId,
            Map<UUID, Boolean> players
    ) throws java.sql.SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT DISTINCT player_uuid FROM " + table + " WHERE companion_id = ?"
        )) {
            statement.setString(1, companionId.toString());
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    String raw = result.getString(1);
                    if (raw != null && !raw.isBlank()) {
                        players.put(UUID.fromString(raw), Boolean.TRUE);
                    }
                }
            }
        }
    }

    private static void deletePair(
            java.sql.Connection connection,
            String table,
            UUID companionId,
            UUID playerId
    ) throws java.sql.SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM " + table + " WHERE companion_id = ? AND player_uuid = ?"
        )) {
            statement.setString(1, companionId.toString());
            statement.setString(2, playerId.toString());
            statement.executeUpdate();
        }
    }

    private static void deleteCompanion(
            java.sql.Connection connection,
            String table,
            UUID companionId
    ) throws java.sql.SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM " + table + " WHERE companion_id = ?"
        )) {
            statement.setString(1, companionId.toString());
            statement.executeUpdate();
        }
    }
}
