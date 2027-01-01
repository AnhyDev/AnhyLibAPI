# Database module

All database functionality is part of `ink.anh.api.database`. Existing `LibraryManager`, `DatabaseManager`, `AbstractTable`, `AbstractTableRegistrar`, `MySQLDatabaseManager`, `SQLiteDatabaseManager`, and `MySQLConfig` remain. Old table implementations keep their constructors and methods.

The new methods `update`, `query`, `transaction`, `updateAsync`, `queryAsync`, `transactionAsync`, and `applyMigrations` are defined on `DatabaseManager` and reuse `getConnection()`. Statements/results are closed; the shared connection is not. All new operations synchronize on this connection, but direct legacy JDBC access is not automatically serialized. Never use the same raw connection concurrently without coordination.

```java
DatabaseManager db = libraryManager.getDatabaseManager();
db.update("UPDATE players SET coins=? WHERE uuid=?", 20, uuid.toString());
var coins = db.query("SELECT coins FROM players WHERE uuid=?", row -> row.getInt(1), uuid.toString());
db.transaction(session -> { session.update("DELETE FROM players WHERE uuid=?", uuid.toString()); return null; });
```

Async helpers use one lazy daemon worker and a bounded queue of 256 pending tasks per manager. Do not call Bukkit APIs from async callbacks. Await important writes before closing a manager with `shutdown()`.

Migrations are never run automatically. On existing databases, take backups and inspect schema before calling `applyMigrations(baseline, steps...)`; the history is stored by plugin name in `anhy_schema_history`. SQLite migration operations are transactional; MySQL DDL can implicitly commit, and an interrupted migration may require manual intervention.
