package ink.anh.api.database;

import ink.anh.api.LibraryManager;
import ink.anh.api.lingo.lang.LanguageManager;
import org.bukkit.plugin.Plugin;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Opt-in: use a disposable database schema, never a production schema. */
public class MySQLIntegrationTest {

    @Test
    public void jdbcTransactionsReconnectAndMigrationReservation() throws Exception {
        String schema = System.getenv("ANHY_TEST_MYSQL_DATABASE");
        assumeTrue("Set ANHY_TEST_MYSQL_DATABASE to a disposable schema", schema != null && !schema.isBlank());
        String suffix = UUID.randomUUID().toString().replace("-", "");
        String pluginId = "Audit_" + suffix;
        String table = "audit_" + suffix;
        String host = System.getenv().getOrDefault("ANHY_TEST_MYSQL_HOST", "127.0.0.1");
        int port = Integer.parseInt(System.getenv().getOrDefault("ANHY_TEST_MYSQL_PORT", "3306"));
        String user = System.getenv().getOrDefault("ANHY_TEST_MYSQL_USER", "root");
        String password = System.getenv().getOrDefault("ANHY_TEST_MYSQL_PASSWORD", "");
        Plugin plugin = (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(),
            new Class<?>[]{Plugin.class}, (p, m, args) -> switch (m.getName()) {
                case "getName" -> pluginId;
                case "getLogger" -> Logger.getLogger(pluginId);
                default -> null;
            });
        LibraryManager library = new LibraryManager(plugin) {
            public Plugin getPlugin() { return plugin; }
            public String getPluginName() { return pluginId; }
            public LanguageManager getLanguageManager() { return null; }
            public String getDefaultLang() { return "en"; }
            public boolean isDebug() { return false; }
            public MySQLConfig getMySQLConfig() {
                return new MySQLConfig(host, port, schema, user, password, "", false, false, true);
            }
            public DatabaseManager getDatabaseManager() { return null; }
        };
        var db = new MySQLDatabaseManager(library, null);
        try {
            Connection original = db.getConnection();
            assertNotNull(original);
            db.initialize();
            assertSame(original, db.getConnection());
            var create = new Migration(1, "create", tx ->
                tx.update("CREATE TABLE " + table + " (name VARCHAR(100)) ENGINE=InnoDB"));
            db.applyMigrations(0, create);
            db.applyMigrations(null, create);
            db.updateAsync("INSERT INTO " + table + " VALUES (?)", "kept").get(5, TimeUnit.SECONDS);
            assertThrows(SQLException.class, () -> db.transaction(tx -> {
                db.transaction(inner -> inner.update("DELETE FROM " + table));
                throw new SQLException("rollback");
            }));
            assertEquals(List.of("kept"), db.query("SELECT name FROM " + table, row -> row.getString(1)));
            assertTrue(original.getAutoCommit());

            var broken = new Migration(2, "broken", tx -> {
                tx.update("ALTER TABLE " + table + " ADD COLUMN extra INTEGER");
                tx.update("DELETE FROM " + table);
                throw new SQLException("abort");
            });
            assertThrows(SQLException.class, () -> db.applyMigrations(null, create, broken));
            assertEquals(List.of("kept"), db.query("SELECT name FROM " + table, row -> row.getString(1)));
            assertEquals(List.of(1), db.query("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=? AND column_name='extra'",
                row -> row.getInt(1), table));
            assertEquals(List.of(0), db.query("SELECT applied FROM anhy_schema_history WHERE plugin_id=? AND version_id=2",
                row -> row.getInt(1), pluginId));
            assertThrows(IllegalStateException.class, () -> db.applyMigrations(null, create, broken));
            db.closeConnection();
            assertTrue(original.isClosed());
            assertNotSame(original, db.getConnection());
        } finally {
            try {
                if (db.getConnection() != null) {
                    db.update("DROP TABLE IF EXISTS " + table);
                    db.update("DELETE FROM anhy_schema_history WHERE plugin_id=?", pluginId);
                }
            } finally { db.shutdown(); }
        }
    }
}
