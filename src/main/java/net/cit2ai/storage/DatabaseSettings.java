package net.cit2ai.storage;

import org.bukkit.configuration.file.FileConfiguration;

import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Pattern;

public final class DatabaseSettings {
    private static final Pattern PREFIX = Pattern.compile("[A-Za-z0-9_]*");

    private final DatabaseType type;
    private final String tablePrefix;
    private final String sqliteFile;
    private final String mysqlHost;
    private final int mysqlPort;
    private final String mysqlDatabase;
    private final String mysqlUser;
    private final String mysqlPassword;
    private final int poolMaximumSize;
    private final int poolMinimumIdle;
    private final long connectionTimeoutMs;
    private final long idleTimeoutMs;
    private final long maxLifetimeMs;

    public DatabaseSettings(
            DatabaseType type,
            String tablePrefix,
            String sqliteFile,
            String mysqlHost,
            int mysqlPort,
            String mysqlDatabase,
            String mysqlUser,
            String mysqlPassword,
            int poolMaximumSize,
            int poolMinimumIdle,
            long connectionTimeoutMs,
            long idleTimeoutMs,
            long maxLifetimeMs
    ) {
        this.type = type == null ? DatabaseType.SQLITE : type;
        this.tablePrefix = sanitizePrefix(tablePrefix);
        this.sqliteFile = sqliteFile == null || sqliteFile.isBlank() ? "memory.db" : sqliteFile.trim();
        this.mysqlHost = mysqlHost == null || mysqlHost.isBlank() ? "127.0.0.1" : mysqlHost.trim();
        this.mysqlPort = mysqlPort <= 0 ? 3306 : mysqlPort;
        this.mysqlDatabase = mysqlDatabase == null || mysqlDatabase.isBlank() ? "minecraft" : mysqlDatabase.trim();
        this.mysqlUser = mysqlUser == null ? "" : mysqlUser;
        this.mysqlPassword = mysqlPassword == null ? "" : mysqlPassword;
        this.poolMaximumSize = Math.max(1, poolMaximumSize);
        this.poolMinimumIdle = Math.max(0, Math.min(poolMinimumIdle, this.poolMaximumSize));
        this.connectionTimeoutMs = Math.max(1000L, connectionTimeoutMs);
        this.idleTimeoutMs = Math.max(10000L, idleTimeoutMs);
        this.maxLifetimeMs = Math.max(30000L, maxLifetimeMs);
    }

    public static DatabaseSettings sqlite(Path databaseFile) {
        return sqlite(databaseFile.getFileName().toString(), "cit2ai_");
    }

    public static DatabaseSettings sqlite(String sqliteFile, String tablePrefix) {
        return new DatabaseSettings(
                DatabaseType.SQLITE,
                tablePrefix,
                sqliteFile,
                "127.0.0.1",
                3306,
                "minecraft",
                "",
                "",
                4,
                1,
                10000L,
                600000L,
                1800000L
        );
    }

    public static DatabaseSettings from(FileConfiguration config) {
        DatabaseType type = DatabaseType.fromConfig(config.getString("database.type", "sqlite"));
        String sqliteFile = config.getString("database.sqlite.file", config.getString("memory.database-file", "memory.db"));
        int defaultPool = type == DatabaseType.MYSQL ? 10 : 4;
        String user = config.getString("database.mysql.user", config.getString("database.mysql.username", ""));
        return new DatabaseSettings(
                type,
                config.getString("database.table-prefix", "cit2ai_"),
                sqliteFile,
                config.getString("database.mysql.host", "127.0.0.1"),
                config.getInt("database.mysql.port", 3306),
                config.getString("database.mysql.database", "minecraft"),
                user,
                config.getString("database.mysql.password", ""),
                config.getInt("database.mysql.pool.maximum-size", config.getInt("database.pool.maximum-size", defaultPool)),
                config.getInt("database.mysql.pool.minimum-idle", config.getInt("database.pool.minimum-idle", 1)),
                config.getLong("database.mysql.pool.connection-timeout-ms", config.getLong("database.pool.connection-timeout-ms", 10000L)),
                config.getLong("database.mysql.pool.idle-timeout-ms", config.getLong("database.pool.idle-timeout-ms", 600000L)),
                config.getLong("database.mysql.pool.max-lifetime-ms", config.getLong("database.pool.max-lifetime-ms", 1800000L))
        );
    }

    public static String sanitizePrefix(String raw) {
        if (raw == null) {
            return "cit2ai_";
        }
        String trimmed = raw.trim();
        if (!PREFIX.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("database.table-prefix may only contain letters, digits, and underscores");
        }
        return trimmed;
    }

    public Path sqlitePath(Path dataFolder) {
        Path file = Path.of(sqliteFile);
        return file.isAbsolute() ? file : dataFolder.resolve(sqliteFile);
    }

    public String jdbcUrl(Path dataFolder) {
        if (type == DatabaseType.MYSQL) {
            return "jdbc:mysql://" + mysqlHost + ":" + mysqlPort + "/" + mysqlDatabase
                    + "?useUnicode=true&characterEncoding=utf8&useSSL=false&allowPublicKeyRetrieval=true"
                    + "&rewriteBatchedStatements=true";
        }
        return "jdbc:sqlite:" + sqlitePath(dataFolder).toAbsolutePath()
                + "?journal_mode=WAL&busy_timeout=5000";
    }

    public SqlDialect dialect() {
        return type == DatabaseType.MYSQL ? SqlDialect.MYSQL : SqlDialect.SQLITE;
    }

    public DatabaseType type() { return type; }
    public String tablePrefix() { return tablePrefix; }
    public String sqliteFile() { return sqliteFile; }
    public String mysqlHost() { return mysqlHost; }
    public int mysqlPort() { return mysqlPort; }
    public String mysqlDatabase() { return mysqlDatabase; }
    public String mysqlUser() { return mysqlUser; }
    public String mysqlPassword() { return mysqlPassword; }
    public int poolMaximumSize() { return poolMaximumSize; }
    public int poolMinimumIdle() { return poolMinimumIdle; }
    public long connectionTimeoutMs() { return connectionTimeoutMs; }
    public long idleTimeoutMs() { return idleTimeoutMs; }
    public long maxLifetimeMs() { return maxLifetimeMs; }

    public String describe() {
        if (type == DatabaseType.MYSQL) {
            return "MySQL " + mysqlHost + ":" + mysqlPort + "/" + mysqlDatabase + " prefix=" + tablePrefix;
        }
        return "SQLite " + sqliteFile + " prefix=" + tablePrefix;
    }

    public String typeName() {
        return type.name().toLowerCase(Locale.ROOT);
    }
}
