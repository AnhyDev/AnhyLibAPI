# Database module

All database functionality is part of `ink.anh.api.database`. Existing `LibraryManager`, `DatabaseManager`, `AbstractTable`, `AbstractTableRegistrar`, `MySQLDatabaseManager`, `SQLiteDatabaseManager`, and `MySQLConfig` remain. Old table implementations keep their constructors and methods.

The new methods `update`, `query`, `transaction`, `updateAsync`, `queryAsync`, `transactionAsync`, and `applyMigrations` are defined on `DatabaseManager` and reuse `getConnection()`. Statements/results are closed; the built-in shared connection is retained. Custom managers returning fresh connections have those connections closed at the end of a managed operation (including legacy `executeTransaction`); custom shared managers can override `isSharedConnection`. Managed operations serialize per manager and nested calls reuse the same connection. Direct legacy JDBC access is not automatically serialized. Never use the same raw connection concurrently without coordination.

```java
DatabaseManager db = libraryManager.getDatabaseManager();
db.update("UPDATE players SET coins=? WHERE uuid=?", 20, uuid.toString());
var coins = db.query("SELECT coins FROM players WHERE uuid=?", row -> row.getInt(1), uuid.toString());
db.transaction(session -> { session.update("DELETE FROM players WHERE uuid=?", uuid.toString()); return null; });
```

Async helpers use one lazy daemon worker and a bounded queue of 256 pending tasks per manager. Do not call Bukkit APIs from async callbacks. Await important writes before closing a manager with `shutdown()`, which rejects new work, cancels queued operations, and waits for active managed SQL. Closing or reloading also cancels queued work. Avoid submitting async operations from inside a SQL callback; use the current session for nested SQL.

Migrations are never run automatically. On existing databases, take backups and inspect schema before calling `applyMigrations(baseline, steps...)`; the history is stored by plugin name in `anhy_schema_history`. SQLite migration operations are transactional; MySQL DDL can implicitly commit, and an interrupted migration may require manual intervention (an incomplete history entry blocks subsequent migration attempts). Coordinate migrations externally if multiple server instances share one database. Migrations must start outside an existing transaction.

## Integration tests

Run `mvn clean package` for the default suite, which uses real SQLite JDBC. To also run the MySQL-compatible JDBC integration test, set `ANHY_TEST_MYSQL_DATABASE` to a **disposable test schema**, and optionally set `ANHY_TEST_MYSQL_HOST`, `ANHY_TEST_MYSQL_PORT`, `ANHY_TEST_MYSQL_USER`, and `ANHY_TEST_MYSQL_PASSWORD`; then run the same command. The test leaves the history table in the schema, and removes its own rows and temporary table. The JDBC drivers are test dependencies only.
