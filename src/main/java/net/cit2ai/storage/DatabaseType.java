package net.cit2ai.storage;

import java.util.Locale;

public enum DatabaseType {
    SQLITE,
    MYSQL;

    public static DatabaseType fromConfig(String raw) {
        if (raw == null || raw.isBlank()) {
            return SQLITE;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "mysql", "mariadb" -> MYSQL;
            default -> SQLITE;
        };
    }
}
