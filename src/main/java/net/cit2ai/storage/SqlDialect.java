package net.cit2ai.storage;

public enum SqlDialect {
    SQLITE,
    MYSQL;

    public String autoIncrementPrimaryKey() {
        return this == MYSQL
                ? "BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY"
                : "INTEGER PRIMARY KEY AUTOINCREMENT";
    }

    public String blobType() {
        return this == MYSQL ? "LONGBLOB" : "BLOB";
    }

    public String booleanType() {
        return this == MYSQL ? "TINYINT(1) NOT NULL" : "INTEGER NOT NULL";
    }

    public String upsertRelationshipSql(String table) {
        if (this == MYSQL) {
            return "INSERT INTO " + table + " (npc_uuid, player_uuid, note, updated_at) VALUES (?, ?, ?, ?) "
                    + "ON DUPLICATE KEY UPDATE note = VALUES(note), updated_at = VALUES(updated_at)";
        }
        return "INSERT INTO " + table + " (npc_uuid, player_uuid, note, updated_at) VALUES (?, ?, ?, ?) "
                + "ON CONFLICT(npc_uuid, player_uuid) DO UPDATE SET note = excluded.note, updated_at = excluded.updated_at";
    }

    public String upsertSummarySql(String table) {
        if (this == MYSQL) {
            return "INSERT INTO " + table + " (npc_uuid, player_uuid, summary, updated_at) VALUES (?, ?, ?, ?) "
                    + "ON DUPLICATE KEY UPDATE summary = VALUES(summary), updated_at = VALUES(updated_at)";
        }
        return "INSERT INTO " + table + " (npc_uuid, player_uuid, summary, updated_at) VALUES (?, ?, ?, ?) "
                + "ON CONFLICT(npc_uuid, player_uuid) DO UPDATE SET summary = excluded.summary, updated_at = excluded.updated_at";
    }

    public String upsertMetaSql(String table) {
        if (this == MYSQL) {
            return "INSERT INTO " + table + " (meta_key, meta_value) VALUES (?, ?) "
                    + "ON DUPLICATE KEY UPDATE meta_value = VALUES(meta_value)";
        }
        return "INSERT INTO " + table + " (meta_key, meta_value) VALUES (?, ?) "
                + "ON CONFLICT(meta_key) DO UPDATE SET meta_value = excluded.meta_value";
    }

    public String upsertBindingSql(String table) {
        if (this == MYSQL) {
            return "INSERT INTO " + table + " (npc_uuid, personality, display_name, allowed_actions, updated_at) "
                    + "VALUES (?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE personality = VALUES(personality), "
                    + "display_name = VALUES(display_name), allowed_actions = VALUES(allowed_actions), "
                    + "updated_at = VALUES(updated_at)";
        }
        return "INSERT INTO " + table + " (npc_uuid, personality, display_name, allowed_actions, updated_at) "
                + "VALUES (?, ?, ?, ?, ?) ON CONFLICT(npc_uuid) DO UPDATE SET personality = excluded.personality, "
                + "display_name = excluded.display_name, allowed_actions = excluded.allowed_actions, "
                + "updated_at = excluded.updated_at";
    }

    public String insertIgnoreSql(String table, String columns, String placeholders) {
        if (this == MYSQL) {
            return "INSERT IGNORE INTO " + table + " (" + columns + ") VALUES (" + placeholders + ")";
        }
        return "INSERT OR IGNORE INTO " + table + " (" + columns + ") VALUES (" + placeholders + ")";
    }
}
