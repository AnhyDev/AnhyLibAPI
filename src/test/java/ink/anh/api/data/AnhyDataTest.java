package ink.anh.api.data;

import ink.anh.api.core.PluginContext;
import org.bukkit.plugin.Plugin;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class AnhyDataTest {
    private PluginContext context(AnhyDataModule module) {
        Plugin plugin = (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(),
            new Class<?>[]{Plugin.class}, (p, method, args) -> "Example");
        PluginContext context = new PluginContext(plugin);
        context.registerModule(module);
        context.start();
        return context;
    }

    @Test
    public void transactionsAndLifecycle() throws Exception {
        var file = Files.createTempFile("anhy", ".db");
        try {
            AnhyData db;
            try (var ctx = context(AnhyDataModule.sqlite(file))) {
                db = ctx.services().require(AnhyData.class);
                db.update("CREATE TABLE items(name TEXT)");
                String name = "it's ?";
                db.transaction(tx -> tx.update("INSERT INTO items VALUES (?)", name));
                assertThrows(IllegalArgumentException.class, () -> db.transaction(tx -> {
                    tx.update("DELETE FROM items");
                    throw new IllegalArgumentException();
                }));
                assertThrows(SQLException.class, () -> db.transaction(tx -> {
                    tx.update("DELETE FROM items");
                    return tx.update("INVALID SQL");
                }));
                assertEquals(List.of(name), db.queryAsync("SELECT name FROM items WHERE name = ?",
                    row -> row.getString(1), name).get(5, TimeUnit.SECONDS));
                assertThrows(ExecutionException.class, () -> db.updateAsync("INVALID SQL").get());
            }
            assertTrue(db.updateAsync("DELETE FROM items").isCompletedExceptionally());
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    public void migrationRequiresBaselineAndRunsOnlyOnce() throws Exception {
        var file = Files.createTempFile("anhy", ".db");
        var first = new Migration(1, "original", tx -> tx.update("CREATE TABLE items(name TEXT)"));
        var second = new Migration(2, "seed", tx -> tx.update("INSERT INTO items VALUES (?)", "one"));
        try {
            try (var ctx = context(AnhyDataModule.sqlite(file))) {
                ctx.services().require(AnhyData.class).update("CREATE TABLE items(name TEXT)");
            }
            assertThrows(IllegalStateException.class, () ->
                context(AnhyDataModule.sqlite(file).migrations(first, second)));
            for (int i = 0; i < 2; i++) {
                var module = AnhyDataModule.sqlite(file).migrations(second, first);
                if (i == 0) module.baseline(1);
                try (var ctx = context(module)) {
                    assertEquals(List.of("one"), ctx.services().require(AnhyData.class)
                        .query("SELECT name FROM items", row -> row.getString(1)));
                }
            }
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    public void failedSqliteMigrationCanBeRetriedAndHistoryIsChecked() throws Exception {
        var file = Files.createTempFile("anhy", ".db");
        var first = new Migration(1, "items", tx -> tx.update("CREATE TABLE items(name TEXT)"));
        var broken = new Migration(2, "seed", tx -> {
            tx.update("INSERT INTO items VALUES (?)", "bad");
            throw new SQLException("abort");
        });
        try {
            assertThrows(IllegalStateException.class, () ->
                context(AnhyDataModule.sqlite(file).migrations(first, broken)));
            var fixed = new Migration(2, "seed", tx -> tx.update("INSERT INTO items VALUES (?)", "ok"));
            try (var ctx = context(AnhyDataModule.sqlite(file).migrations(first, fixed))) {
                var db = ctx.services().require(AnhyData.class);
                assertEquals(List.of("ok"), db.query("SELECT name FROM items", row -> row.getString(1)));
                assertEquals(Integer.valueOf(1), db.transactionAsync(tx ->
                    tx.update("DELETE FROM items")).get(5, TimeUnit.SECONDS));
            }
            assertThrows(IllegalStateException.class, () ->
                context(AnhyDataModule.sqlite(file).migrations(first)));
            assertThrows(IllegalArgumentException.class, () ->
                AnhyDataModule.sqlite(file).migrations(first, first));
        } finally {
            Files.deleteIfExists(file);
        }
    }
}
