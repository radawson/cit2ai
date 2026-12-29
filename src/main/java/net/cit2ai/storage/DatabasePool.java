package net.cit2ai.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

public final class DatabasePool implements AutoCloseable {
    private final DatabaseSettings settings;
    private final SqlDialect dialect;
    private final TableNames tables;
    private final HikariDataSource dataSource;

    private DatabasePool(DatabaseSettings settings, HikariDataSource dataSource) {
        this.settings = settings;
        this.dialect = settings.dialect();
        this.tables = new TableNames(settings.tablePrefix());
        this.dataSource = dataSource;
    }

    public static DatabasePool open(DatabaseSettings settings, Path dataFolder) {
        HikariConfig config = new HikariConfig();
        config.setPoolName("cit2ai-" + settings.typeName());
        config.setJdbcUrl(settings.jdbcUrl(dataFolder));
        config.setMaximumPoolSize(settings.poolMaximumSize());
        config.setMinimumIdle(settings.poolMinimumIdle());
        config.setConnectionTimeout(settings.connectionTimeoutMs());
        config.setIdleTimeout(settings.idleTimeoutMs());
        config.setMaxLifetime(settings.maxLifetimeMs());
        config.setAutoCommit(true);
        if (settings.type() == DatabaseType.MYSQL) {
            config.setDriverClassName(JdbcDrivers.mysql());
            config.setUsername(settings.mysqlUser());
            config.setPassword(settings.mysqlPassword());
        } else {
            config.setDriverClassName(JdbcDrivers.sqlite());
            config.setMaximumPoolSize(Math.max(1, settings.poolMaximumSize()));
        }
        HikariDataSource dataSource = new HikariDataSource(config);
        DatabasePool pool = new DatabasePool(settings, dataSource);
        try (Connection connection = pool.connection()) {
            if (!connection.isValid(5)) {
                throw new SQLException("Database connection was not valid");
            }
        } catch (SQLException ex) {
            pool.close();
            throw new IllegalStateException("Unable to open " + settings.describe(), ex);
        }
        return pool;
    }

    public Connection connection() throws SQLException {
        Connection connection = dataSource.getConnection();
        if (dialect == SqlDialect.SQLITE) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("PRAGMA foreign_keys=ON");
                statement.execute("PRAGMA busy_timeout=5000");
                statement.execute("PRAGMA synchronous=NORMAL");
            } catch (SQLException ex) {
                connection.close();
                throw ex;
            }
        }
        return connection;
    }

    public DatabaseSettings settings() { return settings; }
    public SqlDialect dialect() { return dialect; }
    public TableNames tables() { return tables; }

    @Override
    public void close() {
        dataSource.close();
    }
}
