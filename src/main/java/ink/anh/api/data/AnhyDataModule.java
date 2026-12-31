package ink.anh.api.data;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import ink.anh.api.core.LibraryModule;
import ink.anh.api.core.PluginContext;
import ink.anh.api.database.MySQLConfig;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.TreeMap;

/** Register explicitly with a PluginContext before startup. */
public final class AnhyDataModule implements LibraryModule {
    private final HikariConfig config;
    private final boolean sqlite;
    private final TreeMap<Integer, Migration> changes = new TreeMap<>();
    private Integer baseline;
    private AnhyData service;

    private AnhyDataModule(HikariConfig config, boolean sqlite) {
        this.config = config;
        this.sqlite = sqlite;
    }

    public static AnhyDataModule sqlite(Path file) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:sqlite:" + file.toAbsolutePath());
        config.setMaximumPoolSize(1);
        config.setMinimumIdle(1);
        return new AnhyDataModule(config, true);
    }

    public static AnhyDataModule mysql(MySQLConfig mysql, int poolSize) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:mysql://" + mysql.getHost() + ":" + mysql.getPort()
            + "/" + mysql.getDatabase());
        config.setUsername(mysql.getUsername());
        config.setPassword(mysql.getPassword());
        config.addDataSourceProperty("useSSL", String.valueOf(mysql.isUseSSL()));
        config.setMaximumPoolSize(poolSize);
        config.setMinimumIdle(1);
        return new AnhyDataModule(config, false);
    }

    public AnhyDataModule migrations(Migration... migrations) {
        if (service != null) throw new IllegalStateException("Already started");
        for (Migration migration : migrations) {
            if (changes.putIfAbsent(migration.version(), migration) != null) {
                throw new IllegalArgumentException("Duplicate migration " + migration.version());
            }
        }
        return this;
    }

    /** Explicitly acknowledge an existing schema. Zero means no steps applied. */
    public AnhyDataModule baseline(int version) {
        if (service != null) throw new IllegalStateException("Already started");
        if (version < 0) throw new IllegalArgumentException("Negative baseline");
        baseline = version;
        return this;
    }

    @Override
    public String id() { return "anhydata"; }

    @Override
    public void start(PluginContext context) {
        if (service != null) throw new IllegalStateException("Already started");
        if (baseline != null && (changes.isEmpty() || baseline > 0 && !changes.containsKey(baseline))) {
            throw new IllegalArgumentException("Unknown baseline");
        }
        String plugin = context.plugin().getName();
        config.setDriverClassName(sqlite ? "org.sqlite.JDBC" : "com.mysql.cj.jdbc.Driver");
        HikariDataSource pool = new HikariDataSource(config);
        try {
            service = new AnhyData(pool, config.getMaximumPoolSize(), plugin);
            if (!changes.isEmpty()) {
                SchemaHistory.apply(service, plugin, sqlite, changes, baseline);
            }
            context.services().register(AnhyData.class, service);
        } catch (SQLException | RuntimeException | Error failure) {
            if (service == null) pool.close();
            else stop();
            if (failure instanceof SQLException sql) {
                throw new IllegalStateException("Migration failed for " + plugin, sql);
            }
            if (failure instanceof Error error) throw error;
            throw (RuntimeException) failure;
        }
    }

    @Override
    public void stop() {
        if (service != null) service.shutdown();
    }
}
