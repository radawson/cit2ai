package net.cit2ai.storage;

import java.sql.Connection;
import java.sql.SQLException;

public final class Sql {
    private Sql() {
    }

    @FunctionalInterface
    public interface SqlWork<T> {
        T run(Connection connection) throws SQLException;
    }

    public static <T> T withConnection(DatabasePool pool, SqlWork<T> work) {
        try (Connection connection = pool.connection()) {
            return work.run(connection);
        } catch (SQLException ex) {
            throw new IllegalStateException("Database operation failed", ex);
        }
    }

    public static <T> T inTransaction(DatabasePool pool, SqlWork<T> work) {
        try (Connection connection = pool.connection()) {
            boolean previous = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                T result = work.run(connection);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException ex) {
                try {
                    connection.rollback();
                } catch (SQLException rollback) {
                    ex.addSuppressed(rollback);
                }
                if (ex instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw new IllegalStateException("Database transaction failed", ex);
            } finally {
                connection.setAutoCommit(previous);
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Unable to start database transaction", ex);
        }
    }

    public static void inTransaction(DatabasePool pool, SqlConsumer work) {
        inTransaction(pool, connection -> {
            work.run(connection);
            return null;
        });
    }

    @FunctionalInterface
    public interface SqlConsumer {
        void run(Connection connection) throws SQLException;
    }
}
