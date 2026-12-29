package net.cit2ai.storage;

import net.cit2ai.api.ChatTurn;
import net.cit2ai.api.MemoryRecord;
import net.cit2ai.api.MemoryScope;
import net.cit2ai.api.MemoryStore;
import net.cit2ai.memory.CosineSimilarity;
import net.cit2ai.memory.EmbeddingCodec;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public class SqlMemoryStore implements MemoryStore {
    private final DatabasePool pool;
    private final boolean closePool;

    public SqlMemoryStore(DatabasePool pool) {
        this(pool, false);
    }

    public SqlMemoryStore(DatabasePool pool, boolean closePool) {
        this.pool = pool;
        this.closePool = closePool;
    }

    public DatabasePool pool() {
        return pool;
    }

    @Override
    public void appendTurn(UUID npcId, UUID playerId, String role, String content) {
        Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO " + pool.tables().conversationTurns()
                            + " (npc_uuid, player_uuid, role, content, created_at) VALUES (?, ?, ?, ?, ?)"
            )) {
                statement.setString(1, npcId.toString());
                statement.setString(2, playerId.toString());
                statement.setString(3, role);
                statement.setString(4, content);
                statement.setLong(5, Instant.now().toEpochMilli());
                statement.executeUpdate();
            }
            return null;
        });
    }

    @Override
    public List<ChatTurn> recentTurns(UUID npcId, UUID playerId, int limit) {
        return Sql.withConnection(pool, connection -> recentTurns(connection, npcId, playerId, limit));
    }

    @Override
    public int turnCount(UUID npcId, UUID playerId) {
        return Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT COUNT(*) FROM " + pool.tables().conversationTurns()
                            + " WHERE npc_uuid = ? AND player_uuid = ?"
            )) {
                statement.setString(1, npcId.toString());
                statement.setString(2, playerId.toString());
                try (ResultSet rs = statement.executeQuery()) {
                    return rs.next() ? rs.getInt(1) : 0;
                }
            }
        });
    }

    @Override
    public void savePlayerMemory(UUID npcId, UUID playerId, String content, float[] embedding) {
        if (content == null || content.isBlank()) {
            return;
        }
        Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO " + pool.tables().playerMemories()
                            + " (npc_uuid, player_uuid, content, embedding, created_at) VALUES (?, ?, ?, ?, ?)"
            )) {
                statement.setString(1, npcId.toString());
                statement.setString(2, playerId.toString());
                statement.setString(3, content.trim());
                statement.setBytes(4, EmbeddingCodec.encode(embedding));
                statement.setLong(5, Instant.now().toEpochMilli());
                statement.executeUpdate();
            }
            return null;
        });
    }

    @Override
    public void saveWorldFact(UUID npcId, String content, float[] embedding) {
        if (content == null || content.isBlank()) {
            return;
        }
        Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO " + pool.tables().worldFacts()
                            + " (npc_uuid, content, embedding, created_at) VALUES (?, ?, ?, ?)"
            )) {
                statement.setString(1, npcId.toString());
                statement.setString(2, content.trim());
                statement.setBytes(3, EmbeddingCodec.encode(embedding));
                statement.setLong(4, Instant.now().toEpochMilli());
                statement.executeUpdate();
            }
            return null;
        });
    }

    @Override
    public void saveRelationshipNote(UUID npcId, UUID playerId, String note) {
        Sql.withConnection(pool, connection -> {
            saveRelationshipNote(connection, npcId, playerId, note);
            return null;
        });
    }

    @Override
    public Optional<String> relationshipNote(UUID npcId, UUID playerId) {
        return Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT note FROM " + pool.tables().relationshipNotes()
                            + " WHERE npc_uuid = ? AND player_uuid = ?"
            )) {
                statement.setString(1, npcId.toString());
                statement.setString(2, playerId.toString());
                try (ResultSet rs = statement.executeQuery()) {
                    if (rs.next()) {
                        return Optional.ofNullable(rs.getString(1));
                    }
                }
            }
            return Optional.empty();
        });
    }

    @Override
    public List<MemoryRecord> listPlayerMemories(UUID npcId, UUID playerId) {
        return Sql.withConnection(pool, connection -> queryMemories(
                connection,
                "SELECT id, npc_uuid, player_uuid, content, embedding, created_at FROM "
                        + pool.tables().playerMemories()
                        + " WHERE npc_uuid = ? AND player_uuid = ? ORDER BY id DESC",
                npcId,
                playerId,
                MemoryScope.PLAYER
        ));
    }

    @Override
    public List<MemoryRecord> listWorldFacts(UUID npcId) {
        return Sql.withConnection(pool, connection -> queryMemories(
                connection,
                "SELECT id, npc_uuid, NULL as player_uuid, content, embedding, created_at FROM "
                        + pool.tables().worldFacts()
                        + " WHERE npc_uuid = ? ORDER BY id DESC",
                npcId,
                null,
                MemoryScope.WORLD
        ));
    }

    @Override
    public List<MemoryRecord> retrieveRelevant(
            UUID npcId,
            UUID playerId,
            float[] queryEmbedding,
            int limit,
            double minScore
    ) {
        List<MemoryRecord> candidates = new ArrayList<>();
        candidates.addAll(listPlayerMemories(npcId, playerId));
        candidates.addAll(listWorldFacts(npcId));
        List<MemoryRecord> scored = new ArrayList<>();
        for (MemoryRecord record : candidates) {
            double score;
            if (queryEmbedding == null || queryEmbedding.length == 0 || record.embedding().length == 0) {
                score = 0.0;
            } else {
                score = CosineSimilarity.score(queryEmbedding, record.embedding());
            }
            if (score >= minScore) {
                scored.add(record.withScore(score));
            }
        }
        scored.sort(Comparator.comparingDouble(MemoryRecord::score).reversed());
        if (scored.size() > limit) {
            return List.copyOf(scored.subList(0, limit));
        }
        return List.copyOf(scored);
    }

    @Override
    public void saveSummary(UUID npcId, UUID playerId, String summary) {
        Sql.withConnection(pool, connection -> {
            saveSummary(connection, npcId, playerId, summary);
            return null;
        });
    }

    @Override
    public Optional<String> summary(UUID npcId, UUID playerId) {
        return Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT summary FROM " + pool.tables().conversationSummaries()
                            + " WHERE npc_uuid = ? AND player_uuid = ?"
            )) {
                statement.setString(1, npcId.toString());
                statement.setString(2, playerId.toString());
                try (ResultSet rs = statement.executeQuery()) {
                    if (rs.next()) {
                        return Optional.ofNullable(rs.getString(1));
                    }
                }
            }
            return Optional.empty();
        });
    }

    @Override
    public void pruneTurns(UUID npcId, UUID playerId, int keepRecent) {
        Sql.inTransaction(pool, connection -> {
            pruneTurns(connection, npcId, playerId, keepRecent);
            return null;
        });
    }

    public void saveSummaryAndPrune(UUID npcId, UUID playerId, String summary, int keepRecent) {
        Sql.inTransaction(pool, connection -> {
            saveSummary(connection, npcId, playerId, summary);
            saveRelationshipNote(connection, npcId, playerId, summary);
            pruneTurns(connection, npcId, playerId, keepRecent);
            return null;
        });
    }

    @Override
    public void clearPlayer(UUID playerId) {
        Sql.inTransaction(pool, connection -> {
            executeDelete(connection, "DELETE FROM " + pool.tables().conversationTurns() + " WHERE player_uuid = ?", playerId);
            executeDelete(connection, "DELETE FROM " + pool.tables().playerMemories() + " WHERE player_uuid = ?", playerId);
            executeDelete(connection, "DELETE FROM " + pool.tables().relationshipNotes() + " WHERE player_uuid = ?", playerId);
            executeDelete(connection, "DELETE FROM " + pool.tables().conversationSummaries() + " WHERE player_uuid = ?", playerId);
            return null;
        });
    }

    @Override
    public void clearNpc(UUID npcId) {
        Sql.inTransaction(pool, connection -> {
            executeDelete(connection, "DELETE FROM " + pool.tables().conversationTurns() + " WHERE npc_uuid = ?", npcId);
            executeDelete(connection, "DELETE FROM " + pool.tables().playerMemories() + " WHERE npc_uuid = ?", npcId);
            executeDelete(connection, "DELETE FROM " + pool.tables().worldFacts() + " WHERE npc_uuid = ?", npcId);
            executeDelete(connection, "DELETE FROM " + pool.tables().relationshipNotes() + " WHERE npc_uuid = ?", npcId);
            executeDelete(connection, "DELETE FROM " + pool.tables().conversationSummaries() + " WHERE npc_uuid = ?", npcId);
            return null;
        });
    }

    @Override
    public void clearPlayerForNpc(UUID npcId, UUID playerId) {
        Sql.inTransaction(pool, connection -> {
            deletePair(connection, "DELETE FROM " + pool.tables().conversationTurns()
                    + " WHERE npc_uuid = ? AND player_uuid = ?", npcId, playerId);
            deletePair(connection, "DELETE FROM " + pool.tables().playerMemories()
                    + " WHERE npc_uuid = ? AND player_uuid = ?", npcId, playerId);
            deletePair(connection, "DELETE FROM " + pool.tables().relationshipNotes()
                    + " WHERE npc_uuid = ? AND player_uuid = ?", npcId, playerId);
            deletePair(connection, "DELETE FROM " + pool.tables().conversationSummaries()
                    + " WHERE npc_uuid = ? AND player_uuid = ?", npcId, playerId);
            return null;
        });
    }

    @Override
    public List<ConversationKey> conversationsNeedingSummary(int minTurns) {
        return Sql.withConnection(pool, connection -> {
            String sql = "SELECT npc_uuid, player_uuid, COUNT(*) AS turns FROM " + pool.tables().conversationTurns()
                    + " GROUP BY npc_uuid, player_uuid HAVING COUNT(*) >= ?";
            List<ConversationKey> keys = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setInt(1, minTurns);
                try (ResultSet rs = statement.executeQuery()) {
                    while (rs.next()) {
                        keys.add(new ConversationKey(
                                UUID.fromString(rs.getString("npc_uuid")),
                                UUID.fromString(rs.getString("player_uuid")),
                                rs.getInt("turns")
                        ));
                    }
                }
            }
            return keys;
        });
    }

    public String journalMode() {
        if (pool.dialect() != SqlDialect.SQLITE) {
            return "";
        }
        return Sql.withConnection(pool, connection -> {
            try (Statement statement = connection.createStatement();
                 ResultSet rs = statement.executeQuery("PRAGMA journal_mode")) {
                return rs.next() ? rs.getString(1) : "";
            }
        });
    }

    @Override
    public void close() {
        if (closePool) {
            pool.close();
        }
    }

    private List<ChatTurn> recentTurns(Connection connection, UUID npcId, UUID playerId, int limit) throws SQLException {
        String sql = "SELECT id, npc_uuid, player_uuid, role, content, created_at FROM "
                + pool.tables().conversationTurns()
                + " WHERE npc_uuid = ? AND player_uuid = ? ORDER BY id DESC LIMIT ?";
        List<ChatTurn> turns = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, npcId.toString());
            statement.setString(2, playerId.toString());
            statement.setInt(3, Math.max(1, limit));
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    turns.add(readTurn(rs));
                }
            }
        }
        turns.sort(Comparator.comparingLong(ChatTurn::id));
        return turns;
    }

    private void saveRelationshipNote(Connection connection, UUID npcId, UUID playerId, String note) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                pool.dialect().upsertRelationshipSql(pool.tables().relationshipNotes())
        )) {
            statement.setString(1, npcId.toString());
            statement.setString(2, playerId.toString());
            statement.setString(3, note == null ? "" : note.trim());
            statement.setLong(4, Instant.now().toEpochMilli());
            statement.executeUpdate();
        }
    }

    private void saveSummary(Connection connection, UUID npcId, UUID playerId, String summary) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                pool.dialect().upsertSummarySql(pool.tables().conversationSummaries())
        )) {
            statement.setString(1, npcId.toString());
            statement.setString(2, playerId.toString());
            statement.setString(3, summary == null ? "" : summary.trim());
            statement.setLong(4, Instant.now().toEpochMilli());
            statement.executeUpdate();
        }
    }

    private void pruneTurns(Connection connection, UUID npcId, UUID playerId, int keepRecent) throws SQLException {
        List<ChatTurn> recent = recentTurns(connection, npcId, playerId, Math.max(1, keepRecent));
        if (recent.isEmpty()) {
            return;
        }
        long minKeepId = recent.getFirst().id();
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM " + pool.tables().conversationTurns()
                        + " WHERE npc_uuid = ? AND player_uuid = ? AND id < ?"
        )) {
            statement.setString(1, npcId.toString());
            statement.setString(2, playerId.toString());
            statement.setLong(3, minKeepId);
            statement.executeUpdate();
        }
    }

    private List<MemoryRecord> queryMemories(
            Connection connection,
            String sql,
            UUID npcId,
            UUID playerId,
            MemoryScope scope
    ) throws SQLException {
        List<MemoryRecord> records = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, npcId.toString());
            if (playerId != null) {
                statement.setString(2, playerId.toString());
            }
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    String playerRaw = rs.getString("player_uuid");
                    records.add(new MemoryRecord(
                            rs.getLong("id"),
                            UUID.fromString(rs.getString("npc_uuid")),
                            playerRaw == null ? null : UUID.fromString(playerRaw),
                            scope,
                            rs.getString("content"),
                            EmbeddingCodec.decode(rs.getBytes("embedding")),
                            Instant.ofEpochMilli(rs.getLong("created_at")),
                            0.0
                    ));
                }
            }
        }
        return records;
    }

    private ChatTurn readTurn(ResultSet rs) throws SQLException {
        return new ChatTurn(
                rs.getLong("id"),
                UUID.fromString(rs.getString("npc_uuid")),
                UUID.fromString(rs.getString("player_uuid")),
                rs.getString("role"),
                rs.getString("content"),
                Instant.ofEpochMilli(rs.getLong("created_at"))
        );
    }

    private void executeDelete(Connection connection, String sql, UUID id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, id.toString());
            statement.executeUpdate();
        }
    }

    private void deletePair(Connection connection, String sql, UUID npcId, UUID playerId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, npcId.toString());
            statement.setString(2, playerId.toString());
            statement.executeUpdate();
        }
    }
}
