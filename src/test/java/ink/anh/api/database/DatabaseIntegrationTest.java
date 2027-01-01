package ink.anh.api.database;

import ink.anh.api.LibraryManager;
import ink.anh.api.lingo.lang.LanguageManager;
import org.bukkit.plugin.Plugin;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.Assert.*;

public class DatabaseIntegrationTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private DatabaseManager legacyManager;

    private LibraryManager library() {
        Plugin plugin = (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(),
            new Class<?>[]{Plugin.class}, (p, m, args) -> switch (m.getName()) {
                case "getName" -> "Test";
                case "getDataFolder" -> folder.getRoot();
                case "getLogger" -> Logger.getLogger("Test");
                default -> null;
            });
        return new LibraryManager(plugin) {
            public Plugin getPlugin() { return plugin; }
            public String getPluginName() { return "Test"; }
            public LanguageManager getLanguageManager() { return null; }
            public String getDefaultLang() { return "en"; }
            public boolean isDebug() { return false; }
            public MySQLConfig getMySQLConfig() { return null; }
            public DatabaseManager getDatabaseManager() { return legacyManager; }
        };
    }

    @Test
    public void repeatedInitializeKeepsSharedConnectionAndRollbackWorks() throws Exception {
        var db = new SQLiteDatabaseManager(library(), null);
        try {
            Connection original = db.getConnection();
            db.initialize();
            assertSame(original, db.getConnection());
            db.update("CREATE TABLE items(name TEXT)");
            db.update("INSERT INTO items VALUES (?)", "it's ?");
            assertThrows(SQLException.class, () -> db.transaction(tx -> {
                tx.update("DELETE FROM items");
                throw new SQLException("rollback");
            }));
            assertEquals(List.of("it's ?"), db.queryAsync("SELECT name FROM items",
                row -> row.getString(1)).get(5, TimeUnit.SECONDS));
            assertTrue(original.getAutoCommit());
        } finally { db.shutdown(); }
    }

    @Test
    public void customManagerReturningFreshConnectionsClosesThem() throws Exception {
        String url = "jdbc:sqlite:" + folder.newFile("custom.db");
        class Fresh extends DatabaseManager {
            Connection last;
            Fresh() { super(library(), null); }
            public void initialize() {}
            public String getTablePrefix() { return ""; }
            public Connection getConnection() {
                try { return last = DriverManager.getConnection(url); }
                catch (SQLException ex) { throw new IllegalStateException(ex); }
            }
        }
        Fresh db = new Fresh();
        try {
            db.update("CREATE TABLE items(name TEXT)");
            assertTrue(db.last.isClosed());
            db.transaction(tx -> tx.update("INSERT INTO items VALUES (?)", "one"));
            assertTrue(db.last.isClosed());
            assertEquals(List.of("one"), db.query("SELECT name FROM items", row -> row.getString(1)));
            assertTrue(db.last.isClosed());
            legacyManager = db;
            class LegacyTable extends AbstractTable<String> {
                LegacyTable() { super(library(), "items"); }
                protected void initialize() {}
                public void insert(String value) {
                    executeTransaction(conn -> {
                        try (var statement = conn.prepareStatement("INSERT INTO items VALUES (?)")) {
                            statement.setString(1, value);
                            statement.executeUpdate();
                        }
                    }, "legacy insert");
                }
                public void update(String value) {}
                public <K> void updateField(TableField<K> field) {}
                public void delete(String value) {}
            }
            new LegacyTable().insert("legacy");
            assertTrue(db.last.isClosed());
            assertEquals(List.of("one", "legacy"), db.query("SELECT name FROM items", row -> row.getString(1)));
        } finally { db.shutdown(); }
    }

    @Test
    public void explicitMigrationsAreAtomicAndReplaySafe() throws Exception {
        var db = new SQLiteDatabaseManager(library(), null);
        try {
            Migration first = new Migration(1, "create", tx -> tx.update("CREATE TABLE items(name TEXT)"));
            Migration second = new Migration(2, "seed", tx -> tx.update("INSERT INTO items VALUES (?)", "one"));
            db.applyMigrations(null, first, second);
            db.applyMigrations(null, first, second);
            assertEquals(List.of("one"), db.query("SELECT name FROM items", row -> row.getString(1)));
            Migration broken = new Migration(3, "failure", tx -> {
                tx.update("DELETE FROM items");
                throw new SQLException("abort");
            });
            assertThrows(SQLException.class, () -> db.applyMigrations(null, first, second, broken));
            assertEquals(List.of("one"), db.query("SELECT name FROM items", row -> row.getString(1)));
            assertThrows(IllegalStateException.class, () -> db.applyMigrations(null, first));
        } finally { db.shutdown(); }
    }

    @Test
    public void migrationsRejectAnExistingTransaction() throws Exception {
        var db = new SQLiteDatabaseManager(library(), null);
        try {
            db.getConnection().setAutoCommit(false);
            assertThrows(SQLException.class, () -> db.applyMigrations(null,
                new Migration(1, "create", tx -> tx.update("CREATE TABLE items(name TEXT)"))));
            db.getConnection().rollback();
            db.getConnection().setAutoCommit(true);
        } finally { db.shutdown(); }
    }

    @Test
    public void shutdownRejectsNewOperationsAndClosesConnection() throws Exception {
        var db = new SQLiteDatabaseManager(library(), null);
        Connection connection = db.getConnection();
        db.shutdown();
        assertTrue(connection.isClosed());
        assertThrows(SQLException.class, () -> db.update("CREATE TABLE items(name TEXT)"));
        assertTrue(db.updateAsync("CREATE TABLE items(name TEXT)").isCompletedExceptionally());
    }

    @Test
    public void shutdownCancelsQueuedWorkWithoutInterruptingActiveTransaction() throws Exception {
        var db = new SQLiteDatabaseManager(library(), null);
        db.update("CREATE TABLE items(name TEXT)");
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var running = db.transactionAsync(tx -> {
            entered.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) throw new SQLException("timeout");
            } catch (InterruptedException e) {
                throw new SQLException(e);
            }
            return db.update("INSERT INTO items VALUES (?)", "active");
        });
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        var queued = db.updateAsync("INSERT INTO items VALUES (?)", "queued");
        var closing = java.util.concurrent.CompletableFuture.runAsync(db::shutdown);
        try {
            assertThrows(java.util.concurrent.CancellationException.class, () -> queued.get(5, TimeUnit.SECONDS));
            assertTrue(db.updateAsync("DELETE FROM items").isCompletedExceptionally());
        } finally {
            release.countDown();
            closing.get(5, TimeUnit.SECONDS);
        }
        assertEquals(Integer.valueOf(1), running.get(5, TimeUnit.SECONDS));
        var reopened = new SQLiteDatabaseManager(library(), null);
        try {
            assertEquals(List.of("active"), reopened.query("SELECT name FROM items", row -> row.getString(1)));
        } finally { reopened.shutdown(); }
    }

    @Test
    public void existingTablesNeedExplicitBaselineAndRemainUnchanged() throws Exception {
        var db = new SQLiteDatabaseManager(library(), null);
        try {
            db.update("CREATE TABLE items(name TEXT)");
            db.update("INSERT INTO items VALUES (?)", "existing");
            var first = new Migration(1, "create", tx -> tx.update("CREATE TABLE items(name TEXT)"));
            var second = new Migration(2, "seed", tx -> tx.update("INSERT INTO items VALUES (?)", "new"));
            assertThrows(IllegalStateException.class, () -> db.applyMigrations(null, first, second));
            assertEquals(List.of("existing"), db.query("SELECT name FROM items", row -> row.getString(1)));
            db.applyMigrations(1, second, first);
            db.applyMigrations(null, first, second);
            assertEquals(List.of("existing", "new"), db.query("SELECT name FROM items ORDER BY rowid", row -> row.getString(1)));
        } finally { db.shutdown(); }
    }

    @Test
    public void nestedCallsUseSameTransactionAndSessionExpires() throws Exception {
        var db = new SQLiteDatabaseManager(library(), null);
        try {
            db.update("CREATE TABLE items(name TEXT)");
            assertThrows(IllegalArgumentException.class, () -> db.transaction(tx -> {
                db.update("INSERT INTO items VALUES (?)", "outer");
                db.transaction(nested -> nested.update("INSERT INTO items VALUES (?)", "inner"));
                throw new IllegalArgumentException("abort");
            }));
            assertEquals(List.of(), db.query("SELECT name FROM items", row -> row.getString(1)));
            SqlSession escaped = db.withSession(tx -> tx);
            assertThrows(IllegalStateException.class, () -> escaped.update("DELETE FROM items"));
            assertTrue(db.withSession(tx -> db.updateAsync("DELETE FROM items").isCompletedExceptionally()));
        } finally { db.shutdown(); }
    }
}
