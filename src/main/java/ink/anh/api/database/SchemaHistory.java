package ink.anh.api.database;

import java.sql.SQLException;
import java.util.NavigableMap;

final class SchemaHistory {
    private static final String INSERT = "INSERT INTO anhy_schema_history "
        + "(plugin_id, version_id, step_name, applied) VALUES (?, ?, ?, ?)";
    private record Entry(int version, String name, boolean applied) {}

    static void apply(DatabaseManager db, String plugin, boolean sqlite,
                      NavigableMap<Integer, Migration> changes, Integer baseline) throws SQLException {
        String tables = sqlite
            ? "SELECT name FROM sqlite_master WHERE type='table' AND name NOT GLOB 'sqlite_*' "
                + "AND name <> 'anhy_schema_history' LIMIT 1"
            : "SELECT TABLE_NAME FROM information_schema.tables WHERE TABLE_SCHEMA=DATABASE() "
                + "AND TABLE_TYPE='BASE TABLE' AND TABLE_NAME <> 'anhy_schema_history' LIMIT 1";
        boolean existing = !db.query(tables, row -> row.getString(1)).isEmpty();
        if (existing && baseline == null) {
            String history = sqlite
                ? "SELECT name FROM sqlite_master WHERE type='table' AND name='anhy_schema_history'"
                : "SELECT TABLE_NAME FROM information_schema.tables WHERE TABLE_SCHEMA=DATABASE() "
                    + "AND TABLE_NAME='anhy_schema_history'";
            if (db.query(history, row -> row.getString(1)).isEmpty()) {
                throw new IllegalStateException("Existing tables require an explicit baseline for " + plugin);
            }
        }
        db.update("CREATE TABLE IF NOT EXISTS anhy_schema_history ("
            + "plugin_id VARCHAR(128) NOT NULL, version_id INTEGER NOT NULL, "
            + "step_name VARCHAR(160) NOT NULL, applied INTEGER NOT NULL, "
            + "PRIMARY KEY(plugin_id, version_id))");
        var entries = db.query("SELECT version_id, step_name, applied FROM anhy_schema_history "
            + "WHERE plugin_id=? ORDER BY version_id",
            row -> new Entry(row.getInt(1), row.getString(2), row.getInt(3) == 1), plugin);
        if (entries.isEmpty()) {
            if (existing && baseline == null) {
                throw new IllegalStateException("Existing tables require an explicit baseline for " + plugin);
            }
            if (!existing && baseline != null && baseline > 0) {
                throw new IllegalStateException("Cannot skip migrations on an empty database");
            }
            if (baseline != null && baseline > 0) {
                db.transaction(tx -> {
                    for (Migration step : changes.headMap(baseline, true).values()) {
                        tx.update(INSERT, plugin, step.version(), step.name(), 1);
                    }
                    return null;
                });
            }
        }
        var remaining = changes.values().iterator();
        for (Entry entry : entries) {
            if (!entry.applied() || !remaining.hasNext()) throw mismatch(plugin, entry);
            Migration step = remaining.next();
            if (step.version() != entry.version() || !step.name().equals(entry.name())) {
                throw mismatch(plugin, entry);
            }
        }
        while (remaining.hasNext()) {
            Migration step = remaining.next();
            if (entries.isEmpty() && baseline != null && step.version() <= baseline) continue;
            // MySQL DDL may commit implicitly. Reserve the version durably before executing it.
            if (!sqlite) db.update(INSERT, plugin, step.version(), step.name(), 0);
            db.transaction(tx -> {
                if (sqlite) tx.update(INSERT, plugin, step.version(), step.name(), 0);
                step.change().apply(tx);
                if (tx.update("UPDATE anhy_schema_history SET applied=1 "
                        + "WHERE plugin_id=? AND version_id=? AND applied=0", plugin, step.version()) != 1) {
                    throw new SQLException("Lost migration reservation " + step.version());
                }
                return null;
            });
        }
    }

    private static IllegalStateException mismatch(String plugin, Entry entry) {
        return new IllegalStateException("Incomplete or incompatible migration for " + plugin + ": " + entry);
    }
}
