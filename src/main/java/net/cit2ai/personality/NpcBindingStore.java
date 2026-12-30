package net.cit2ai.personality;

import net.cit2ai.api.ActionType;
import net.cit2ai.config.PluginSettings;
import net.cit2ai.conversation.DelayMessageSet;
import net.cit2ai.storage.DatabasePool;
import net.cit2ai.storage.LegacyMigrator;
import net.cit2ai.storage.Sql;
import net.cit2ai.storage.TableNames;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-NPC assignments and overrides stored in SQL, with an in-memory cache
 * so gameplay reads do not wait on the database.
 */
public final class NpcBindingStore {
    private final DatabasePool pool;
    private final Object cacheLock = new Object();
    private final Set<UUID> dirty = ConcurrentHashMap.newKeySet();
    private volatile Map<UUID, NpcBinding> bindings = new ConcurrentHashMap<>();

    public NpcBindingStore(DatabasePool pool) {
        this.pool = pool;
    }

    public void reload() {
        Map<UUID, NpcBinding> loaded = new ConcurrentHashMap<>(Sql.withConnection(pool, this::loadAll));
        synchronized (cacheLock) {
            for (UUID npcId : dirty) {
                NpcBinding pending = bindings.get(npcId);
                if (pending != null) {
                    loaded.put(npcId, pending);
                } else {
                    loaded.remove(npcId);
                }
            }
            this.bindings = loaded;
        }
    }

    public Optional<NpcBinding> find(UUID npcId) {
        return Optional.ofNullable(bindings.get(npcId));
    }

    public NpcBinding getOrCreate(UUID npcId, String displayName) {
        synchronized (cacheLock) {
            NpcBinding existing = bindings.get(npcId);
            if (existing != null) {
                return existing;
            }
            NpcBinding created = NpcBinding.create(npcId, "", displayName);
            bindings.put(npcId, created);
            dirty.add(npcId);
            return created;
        }
    }

    public void remember(NpcBinding binding) {
        synchronized (cacheLock) {
            bindings.put(binding.npcId(), binding);
            dirty.add(binding.npcId());
        }
    }

    public synchronized void save(NpcBinding binding) {
        remember(binding);
        persist(binding);
    }

    public void persist(NpcBinding binding) {
        Sql.inTransaction(pool, connection -> {
            persist(connection, binding);
            return null;
        });
        synchronized (cacheLock) {
            if (bindings.get(binding.npcId()) == binding) {
                dirty.remove(binding.npcId());
            }
        }
    }

    public void forget(UUID npcId) {
        synchronized (cacheLock) {
            bindings.remove(npcId);
            dirty.add(npcId);
        }
    }

    public synchronized void delete(UUID npcId) {
        forget(npcId);
        persistDelete(npcId);
    }

    public void persistDelete(UUID npcId) {
        TableNames tables = pool.tables();
        Sql.inTransaction(pool, connection -> {
            deleteChildren(connection, tables, npcId.toString());
            try (PreparedStatement statement = connection.prepareStatement(
                    "DELETE FROM " + tables.npcBindings() + " WHERE npc_uuid = ?"
            )) {
                statement.setString(1, npcId.toString());
                statement.executeUpdate();
            }
            return null;
        });
        dirty.remove(npcId);
    }

    public List<NpcBinding> all() {
        return new ArrayList<>(bindings.values());
    }

    Map<UUID, NpcBinding> snapshot() {
        return Map.copyOf(bindings);
    }

    private Map<UUID, NpcBinding> loadAll(Connection connection) throws SQLException {
        TableNames tables = pool.tables();
        Map<UUID, Builder> builders = new LinkedHashMap<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT npc_uuid, personality, display_name, allowed_actions FROM " + tables.npcBindings()
        ); ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                UUID npcId = UUID.fromString(rs.getString("npc_uuid"));
                builders.put(npcId, new Builder(
                        npcId,
                        rs.getString("personality"),
                        rs.getString("display_name"),
                        readActions(rs.getString("allowed_actions"))
                ));
            }
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT npc_uuid, name, world, x, y, z FROM " + tables.npcWaypoints()
        ); ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                Builder builder = builders.get(UUID.fromString(rs.getString("npc_uuid")));
                if (builder == null) {
                    continue;
                }
                String name = NpcProfile.normalize(rs.getString("name"));
                builder.waypoints.put(name, new Waypoint(
                        name,
                        rs.getString("world"),
                        rs.getDouble("x"),
                        rs.getDouble("y"),
                        rs.getDouble("z")
                ));
            }
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT npc_uuid, name, swing, sound, particle FROM " + tables.npcEmotes()
        ); ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                Builder builder = builders.get(UUID.fromString(rs.getString("npc_uuid")));
                if (builder == null) {
                    continue;
                }
                String name = NpcProfile.normalize(rs.getString("name"));
                builder.emotes.put(name, new EmoteDefinition(
                        name,
                        rs.getBoolean("swing"),
                        rs.getString("sound"),
                        rs.getString("particle")
                ));
            }
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT npc_uuid, kind, sort_order, message FROM " + tables.npcDelayMessages()
                        + " ORDER BY npc_uuid, kind, sort_order"
        ); ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                Builder builder = builders.get(UUID.fromString(rs.getString("npc_uuid")));
                if (builder == null) {
                    continue;
                }
                builder.addDelayMessage(rs.getString("kind"), rs.getString("message"));
            }
        }
        Map<UUID, NpcBinding> loaded = new LinkedHashMap<>();
        for (Builder builder : builders.values()) {
            loaded.put(builder.npcId, builder.build());
        }
        return loaded;
    }

    private void persist(Connection connection, NpcBinding binding) throws SQLException {
        TableNames tables = pool.tables();
        try (PreparedStatement statement = connection.prepareStatement(
                pool.dialect().upsertBindingSql(tables.npcBindings())
        )) {
            statement.setString(1, binding.npcId().toString());
            statement.setString(2, binding.personality());
            statement.setString(3, binding.displayName());
            statement.setString(4, LegacyMigrator.joinActions(binding));
            statement.setLong(5, Instant.now().toEpochMilli());
            statement.executeUpdate();
        }
        deleteChildren(connection, tables, binding.npcId().toString());
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO " + tables.npcWaypoints()
                        + " (npc_uuid, name, world, x, y, z) VALUES (?, ?, ?, ?, ?, ?)"
        )) {
            for (Waypoint waypoint : binding.waypoints().values()) {
                statement.setString(1, binding.npcId().toString());
                statement.setString(2, waypoint.name());
                statement.setString(3, waypoint.world());
                statement.setDouble(4, waypoint.x());
                statement.setDouble(5, waypoint.y());
                statement.setDouble(6, waypoint.z());
                statement.addBatch();
            }
            statement.executeBatch();
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO " + tables.npcEmotes()
                        + " (npc_uuid, name, swing, sound, particle) VALUES (?, ?, ?, ?, ?)"
        )) {
            for (EmoteDefinition emote : binding.emotes().values()) {
                statement.setString(1, binding.npcId().toString());
                statement.setString(2, emote.name());
                statement.setBoolean(3, emote.swing());
                statement.setString(4, emote.sound() == null ? "" : emote.sound());
                statement.setString(5, emote.particle() == null ? "" : emote.particle());
                statement.addBatch();
            }
            statement.executeBatch();
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO " + tables.npcDelayMessages()
                        + " (npc_uuid, kind, sort_order, message) VALUES (?, ?, ?, ?)"
        )) {
            writeDelayMessages(statement, binding.npcId().toString(), "considering", binding.delayMessages().considering());
            writeDelayMessages(statement, binding.npcId().toString(), "thinking", binding.delayMessages().thinking());
            writeDelayMessages(statement, binding.npcId().toString(), "fallback", binding.delayMessages().fallback());
            statement.executeBatch();
        }
    }

    private static void writeDelayMessages(
            PreparedStatement statement,
            String npcUuid,
            String kind,
            java.util.List<String> messages
    ) throws SQLException {
        int order = 0;
        for (String message : messages) {
            statement.setString(1, npcUuid);
            statement.setString(2, kind);
            statement.setInt(3, order++);
            statement.setString(4, message);
            statement.addBatch();
        }
    }

    private void deleteChildren(Connection connection, TableNames tables, String npcUuid) throws SQLException {
        try (PreparedStatement waypoints = connection.prepareStatement(
                "DELETE FROM " + tables.npcWaypoints() + " WHERE npc_uuid = ?"
        ); PreparedStatement emotes = connection.prepareStatement(
                "DELETE FROM " + tables.npcEmotes() + " WHERE npc_uuid = ?"
        ); PreparedStatement delayMessages = connection.prepareStatement(
                "DELETE FROM " + tables.npcDelayMessages() + " WHERE npc_uuid = ?"
        )) {
            waypoints.setString(1, npcUuid);
            waypoints.executeUpdate();
            emotes.setString(1, npcUuid);
            emotes.executeUpdate();
            delayMessages.setString(1, npcUuid);
            delayMessages.executeUpdate();
        }
    }

    private static Set<ActionType> readActions(String raw) {
        if (raw == null || raw.isBlank()) {
            return EnumSet.noneOf(ActionType.class);
        }
        return PluginSettings.readActions(List.of(raw.split(",")));
    }

    private static final class Builder {
        private final UUID npcId;
        private final String personality;
        private final String displayName;
        private final Set<ActionType> actions;
        private final Map<String, Waypoint> waypoints = new LinkedHashMap<>();
        private final Map<String, EmoteDefinition> emotes = new LinkedHashMap<>();
        private final java.util.List<String> considering = new java.util.ArrayList<>();
        private final java.util.List<String> thinking = new java.util.ArrayList<>();
        private final java.util.List<String> fallback = new java.util.ArrayList<>();

        private Builder(UUID npcId, String personality, String displayName, Set<ActionType> actions) {
            this.npcId = npcId;
            this.personality = personality;
            this.displayName = displayName;
            this.actions = actions;
        }

        private void addDelayMessage(String kind, String message) {
            if (message == null || message.isBlank()) {
                return;
            }
            DelayMessageSet.Kind parsed = DelayMessageSet.Kind.parse(kind);
            switch (parsed) {
                case THINKING -> thinking.add(message);
                case FALLBACK -> fallback.add(message);
                case CONSIDERING -> considering.add(message);
            }
        }

        private NpcBinding build() {
            return new NpcBinding(
                    npcId,
                    personality,
                    displayName,
                    actions,
                    waypoints,
                    emotes,
                    new DelayMessageSet(considering, thinking, fallback)
            );
        }
    }
}
