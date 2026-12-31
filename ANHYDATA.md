# AnhyData

AnhyData is optional. Existing LibraryManager, DatabaseManager, AbstractTableRegistrar
and AbstractTable plugins keep their constructors, table names and registration flow.
Installing the library alone does not open an AnhyData pool or run migrations.
Keep the original database configuration and files. Avoid running two independent
writers against the same SQLite file during adoption.

## Plugin lifecycle

Use the packaged library JAR with its relocated HikariCP. The server must expose
SLF4J and the selected JDBC driver (org.sqlite.JDBC or com.mysql.cj.jdbc.Driver).
Create the data folder first. Keep the context as a plugin field and close it
from onDisable, including when startup fails.

```java
// In a JavaPlugin, with ink.anh.api.core.PluginContext and ink.anh.api.data.* imported
private PluginContext context;

@Override
public void onEnable() {
    context = new PluginContext(this);
    var module = AnhyDataModule.sqlite(getDataFolder().toPath().resolve("scores.db"));
    module.migrations(new Migration(1, "create scores", tx ->
        tx.update("CREATE TABLE scores (player_id VARCHAR(36) PRIMARY KEY, points INTEGER NOT NULL)")));
    context.registerModule(module);
    context.start();
}

@Override
public void onDisable() {
    if (context != null) context.close();
}
```

For MySQL use AnhyDataModule.mysql(mySQLConfig, 4) in place of the SQLite factory.
The pool manages reconnection. SQL is literal, so include any required table prefix
in trusted SQL identifiers. Bind values with question marks.

```java
AnhyData db = context.services().require(AnhyData.class);
var scores = db.queryAsync("SELECT points FROM scores WHERE player_id = ?",
    row -> row.getInt(1), playerId.toString());

var transfer = db.transactionAsync(tx -> {
    if (tx.update("UPDATE scores SET points = points - 1 WHERE player_id = ? AND points > 0",
            senderId.toString()) != 1) throw new java.sql.SQLException("Cannot debit");
    if (tx.update("UPDATE scores SET points = points + 1 WHERE player_id = ?",
            recipientId.toString()) != 1) throw new java.sql.SQLException("Cannot credit");
    return true;
});
```

Handle exceptional completion and schedule Bukkit work on the server thread.
Do not block that thread waiting for futures. Synchronous query, update and
transaction block the caller. Use only the supplied session inside a transaction.
Map rows immediately and do not retain JDBC resources. SQLite has a single
connection and worker. MySQL has up to poolSize workers. Each queue holds 256
pending jobs. Overload and nested submissions fail the future. Shutdown cancels
queued jobs and interrupts workers. Await important writes before closing.

## Schema changes

Migrations run synchronously during context startup only when explicitly supplied.
Back up the database first. Use one stable plugin name per migration history and
coordinate startup across servers. Supply every released step in each build.
Versions are positive and unique. Steps run in ascending order. Applied version
numbers and names must match the supplied history. Code changes under an unchanged
name are not detected. Add a new version for each change.

For existing tables without plugin history, inspect the schema before choosing
module.baseline(1) to acknowledge version 1 or module.baseline(0) to run all
steps. Remove the baseline setting after successful adoption. No schema inference
or automatic downgrade is performed. The shared anhy_schema_history table is
keyed by plugin name and version. Without migrations it is never created.

SQLite records each change in the same transaction as its SQL. MySQL DDL may
commit implicitly. A failed or interrupted MySQL step leaves applied=0 and
blocks further migrations. Inspect the schema and restore a consistent backup
or reconcile both the database and history manually before restarting.
Use transactional tables for MySQL data changes.
