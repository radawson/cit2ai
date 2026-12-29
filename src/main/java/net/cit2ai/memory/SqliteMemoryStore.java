package net.cit2ai.memory;

import net.cit2ai.storage.DatabasePool;
import net.cit2ai.storage.DatabaseSettings;
import net.cit2ai.storage.SchemaInstaller;
import net.cit2ai.storage.SqlMemoryStore;

import java.nio.file.Path;

/**
 * SQLite-backed memory store used by tests and as the zero-config default.
 */
public final class SqliteMemoryStore extends SqlMemoryStore {
    public SqliteMemoryStore(Path databaseFile) {
        super(open(databaseFile), true);
    }

    private static DatabasePool open(Path databaseFile) {
        Path folder = databaseFile.toAbsolutePath().getParent();
        DatabaseSettings settings = DatabaseSettings.sqlite(databaseFile.getFileName().toString(), "cit2ai_");
        DatabasePool pool = DatabasePool.open(settings, folder == null ? Path.of(".") : folder);
        SchemaInstaller.install(pool);
        return pool;
    }
}
