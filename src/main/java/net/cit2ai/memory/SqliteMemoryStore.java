package net.cit2ai.memory;

import net.cit2ai.api.ChatTurn;
import net.cit2ai.api.MemoryRecord;
import net.cit2ai.api.MemoryScope;
import net.cit2ai.api.MemoryStore;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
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

public final class SqliteMemoryStore implements MemoryStore {
    private final Connection connection;

    public SqliteMemoryStore(Path databaseFile) {
        try {
            Class.forName("org.sqlite.JDBC");
            this.connection = DriverManager.getConnection(
                    "jdbc:sqlite:" + databaseFile.toAbsolutePath() + "?journal_mode=WAL&busy_timeout=5000"
            );
            try (Statement statement = connection.createStatement()) {
                statement.execute("PRAGMA journal_mode=WAL");
                statement.execute("PRAGMA synchronous=NORMAL");
                statement.execute("PRAGMA foreign_keys=ON");
                statement.execute("PRAGMA busy_timeout=5000");
            }
            migrate();
        } catch (ClassNotFoundException | SQLException ex) {
            throw new IllegalStateException("Unable to open SQLite memory store", ex);
        }
    }

    private void migrate() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS conversation_turns (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        npc_uuid TEXT NOT NULL,
                        player_uuid TEXT NOT NULL,
                        role TEXT NOT NULL,
                        content TEXT NOT NULL,
                        created_at INTEGER NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE INDEX IF NOT EXISTS idx_turns_pair
                    ON conversation_turns (npc_uuid, player_uuid, id)
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS player_memories (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        npc_uuid TEXT NOT NULL,
                        player_uuid TEXT NOT NULL,
                        content TEXT NOT NULL,
                        embedding BLOB,
                        created_at INTEGER NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE INDEX IF NOT EXISTS idx_player_memories
                    ON player_memories (npc_uuid, player_uuid)
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS world_facts (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        npc_uuid TEXT NOT NULL,
                        content TEXT NOT NULL,
                        embedding BLOB,
                        created_at INTEGER NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE INDEX IF NOT EXISTS idx_world_facts
                    ON world_facts (npc_uuid)
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS relationship_notes (
                        npc_uuid TEXT NOT NULL,
                        player_uuid TEXT NOT NULL,
                        note TEXT NOT NULL,
                        updated_at INTEGER NOT NULL,
                        PRIMARY KEY (npc_uuid, player_uuid)
                    )
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS conversation_summaries (
                        npc_uuid TEXT NOT NULL,
                        player_uuid TEXT NOT NULL,
                        summary TEXT NOT NULL,
                        updated_at INTEGER NOT NULL,
                        PRIMARY KEY (npc_uuid, player_uuid)
                    )
                    """);
        }
    }

    @Override
    public synchronized void appendTurn(UUID npcId, UUID playerId, String role, String content) {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO conversation_turns (npc_uuid, player_uuid, role, content, created_at) VALUES (?, ?, ?, ?, ?)"
        )) {
            statement.setString(1, npcId.toString());
            statement.setString(2, playerId.toString());
            statement.setString(3, role);
            statement.setString(4, content);
            statement.setLong(5, Instant.now().toEpochMilli());
            statement.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to append conversation turn", ex);
        }
    }

    @Override
    public synchronized List<ChatTurn> recentTurns(UUID npcId, UUID playerId, int limit) {
        String sql = """
                SELECT id, npc_uuid, player_uuid, role, content, created_at
                FROM conversation_turns
                WHERE npc_uuid = ? AND player_uuid = ?
                ORDER BY id DESC
                LIMIT ?
                """;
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
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to read conversation turns", ex);
        }
        turns.sort(Comparator.comparingLong(ChatTurn::id));
        return turns;
    }

    @Override
    public synchronized int turnCount(UUID npcId, UUID playerId) {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT COUNT(*) FROM conversation_turns WHERE npc_uuid = ? AND player_uuid = ?"
        )) {
            statement.setString(1, npcId.toString());
            statement.setString(2, playerId.toString());
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to count conversation turns", ex);
        }
    }

    @Override
    public synchronized void savePlayerMemory(UUID npcId, UUID playerId, String content, float[] embedding) {
        if (content == null || content.isBlank()) {
            return;
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO player_memories (npc_uuid, player_uuid, content, embedding, created_at) VALUES (?, ?, ?, ?, ?)"
        )) {
            statement.setString(1, npcId.toString());
            statement.setString(2, playerId.toString());
            statement.setString(3, content.trim());
            statement.setBytes(4, EmbeddingCodec.encode(embedding));
            statement.setLong(5, Instant.now().toEpochMilli());
            statement.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save player memory", ex);
        }
    }

    @Override
    public synchronized void saveWorldFact(UUID npcId, String content, float[] embedding) {
        if (content == null || content.isBlank()) {
            return;
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO world_facts (npc_uuid, content, embedding, created_at) VALUES (?, ?, ?, ?)"
        )) {
            statement.setString(1, npcId.toString());
            statement.setString(2, content.trim());
            statement.setBytes(3, EmbeddingCodec.encode(embedding));
            statement.setLong(4, Instant.now().toEpochMilli());
            statement.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save world fact", ex);
        }
    }

    @Override
    public synchronized void saveRelationshipNote(UUID npcId, UUID playerId, String note) {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO relationship_notes (npc_uuid, player_uuid, note, updated_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT(npc_uuid, player_uuid) DO UPDATE SET note = excluded.note, updated_at = excluded.updated_at
                """)) {
            statement.setString(1, npcId.toString());
            statement.setString(2, playerId.toString());
            statement.setString(3, note == null ? "" : note.trim());
            statement.setLong(4, Instant.now().toEpochMilli());
            statement.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save relationship note", ex);
        }
    }

    @Override
    public synchronized Optional<String> relationshipNote(UUID npcId, UUID playerId) {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT note FROM relationship_notes WHERE npc_uuid = ? AND player_uuid = ?"
        )) {
            statement.setString(1, npcId.toString());
            statement.setString(2, playerId.toString());
            try (ResultSet rs = statement.executeQuery()) {
                if (rs.next()) {
                    return Optional.ofNullable(rs.getString(1));
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to read relationship note", ex);
        }
        return Optional.empty();
    }

    @Override
    public synchronized List<MemoryRecord> listPlayerMemories(UUID npcId, UUID playerId) {
        return queryMemories(
                "SELECT id, npc_uuid, player_uuid, content, embedding, created_at FROM player_memories WHERE npc_uuid = ? AND player_uuid = ? ORDER BY id DESC",
                npcId,
                playerId,
                MemoryScope.PLAYER
        );
    }

    @Override
    public synchronized List<MemoryRecord> listWorldFacts(UUID npcId) {
        return queryMemories(
                "SELECT id, npc_uuid, NULL as player_uuid, content, embedding, created_at FROM world_facts WHERE npc_uuid = ? ORDER BY id DESC",
                npcId,
                null,
                MemoryScope.WORLD
        );
    }

    @Override
    public synchronized List<MemoryRecord> retrieveRelevant(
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
    public synchronized void saveSummary(UUID npcId, UUID playerId, String summary) {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO conversation_summaries (npc_uuid, player_uuid, summary, updated_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT(npc_uuid, player_uuid) DO UPDATE SET summary = excluded.summary, updated_at = excluded.updated_at
                """)) {
            statement.setString(1, npcId.toString());
            statement.setString(2, playerId.toString());
            statement.setString(3, summary == null ? "" : summary.trim());
            statement.setLong(4, Instant.now().toEpochMilli());
            statement.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save conversation summary", ex);
        }
    }

    @Override
    public synchronized Optional<String> summary(UUID npcId, UUID playerId) {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT summary FROM conversation_summaries WHERE npc_uuid = ? AND player_uuid = ?"
        )) {
            statement.setString(1, npcId.toString());
            statement.setString(2, playerId.toString());
            try (ResultSet rs = statement.executeQuery()) {
                if (rs.next()) {
                    return Optional.ofNullable(rs.getString(1));
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to read conversation summary", ex);
        }
        return Optional.empty();
    }

    @Override
    public synchronized void pruneTurns(UUID npcId, UUID playerId, int keepRecent) {
        List<ChatTurn> recent = recentTurns(npcId, playerId, Math.max(1, keepRecent));
        if (recent.isEmpty()) {
            return;
        }
        long minKeepId = recent.getFirst().id();
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM conversation_turns WHERE npc_uuid = ? AND player_uuid = ? AND id < ?"
        )) {
            statement.setString(1, npcId.toString());
            statement.setString(2, playerId.toString());
            statement.setLong(3, minKeepId);
            statement.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to prune conversation turns", ex);
        }
    }

    @Override
    public synchronized void clearPlayer(UUID playerId) {
        executeDelete("DELETE FROM conversation_turns WHERE player_uuid = ?", playerId);
        executeDelete("DELETE FROM player_memories WHERE player_uuid = ?", playerId);
        executeDelete("DELETE FROM relationship_notes WHERE player_uuid = ?", playerId);
        executeDelete("DELETE FROM conversation_summaries WHERE player_uuid = ?", playerId);
    }

    @Override
    public synchronized void clearNpc(UUID npcId) {
        executeDelete("DELETE FROM conversation_turns WHERE npc_uuid = ?", npcId);
        executeDelete("DELETE FROM player_memories WHERE npc_uuid = ?", npcId);
        executeDelete("DELETE FROM world_facts WHERE npc_uuid = ?", npcId);
        executeDelete("DELETE FROM relationship_notes WHERE npc_uuid = ?", npcId);
        executeDelete("DELETE FROM conversation_summaries WHERE npc_uuid = ?", npcId);
    }

    @Override
    public synchronized void clearPlayerForNpc(UUID npcId, UUID playerId) {
        try {
            deletePair("DELETE FROM conversation_turns WHERE npc_uuid = ? AND player_uuid = ?", npcId, playerId);
            deletePair("DELETE FROM player_memories WHERE npc_uuid = ? AND player_uuid = ?", npcId, playerId);
            deletePair("DELETE FROM relationship_notes WHERE npc_uuid = ? AND player_uuid = ?", npcId, playerId);
            deletePair("DELETE FROM conversation_summaries WHERE npc_uuid = ? AND player_uuid = ?", npcId, playerId);
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to clear player memory for NPC", ex);
        }
    }

    @Override
    public synchronized List<ConversationKey> conversationsNeedingSummary(int minTurns) {
        String sql = """
                SELECT npc_uuid, player_uuid, COUNT(*) AS turns
                FROM conversation_turns
                GROUP BY npc_uuid, player_uuid
                HAVING COUNT(*) >= ?
                """;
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
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list conversations needing summary", ex);
        }
        return keys;
    }

    public synchronized String journalMode() {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("PRAGMA journal_mode")) {
            return rs.next() ? rs.getString(1) : "";
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to read journal mode", ex);
        }
    }

    @Override
    public synchronized void close() {
        try {
            connection.close();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to close SQLite memory store", ex);
        }
    }

    private List<MemoryRecord> queryMemories(String sql, UUID npcId, UUID playerId, MemoryScope scope) {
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
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list memories", ex);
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

    private void executeDelete(String sql, UUID id) {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, id.toString());
            statement.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to clear memory", ex);
        }
    }

    private void deletePair(String sql, UUID npcId, UUID playerId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, npcId.toString());
            statement.setString(2, playerId.toString());
            statement.executeUpdate();
        }
    }
}
