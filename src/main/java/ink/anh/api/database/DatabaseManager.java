package ink.anh.api.database;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import ink.anh.api.LibraryManager;

/**
 * Abstract class for managing database connections and tables.
 * Provides common functionality for different types of database managers.
 */
public abstract class DatabaseManager {
    private LibraryManager manager;
    private AbstractTableRegistrar tableRegistrar;

    protected Connection connection;
    private Map<Class<?>, AbstractTable<?>> tables = new ConcurrentHashMap<>();
    
    /**
     * Constructs an instance of {@code DatabaseManager} with the specified library manager and table registrar.
     *
     * @param manager the library manager responsible for managing the plugin.
     * @param tableRegistrar the table registrar for registering database tables.
     */
    protected DatabaseManager(LibraryManager manager, AbstractTableRegistrar tableRegistrar) {
        this.manager = manager;
        this.tableRegistrar = tableRegistrar;
    }

    /**
     * Gets the library manager associated with this database manager.
     *
     * @return the library manager.
     */
    public LibraryManager getManager() {
        return manager;
    }

    /**
     * Initializes the database connection.
     */
    public abstract void initialize();

    /**
     * Gets the current connection to the database.
     *
     * @return the current connection to the database.
     */
    public abstract Connection getConnection();
    
    /**
     * Gets the table prefix for the database.
     *
     * @return the table prefix.
     */
    public abstract String getTablePrefix();

    /**
     * Registers a table with the specified class and table instance.
     *
     * @param <T> the type of the table.
     * @param clazz the class representing the table.
     * @param table the table instance to be registered.
     */
    public <T> void registerTable(Class<T> clazz, AbstractTable<T> table) {
        tables.put(clazz, table);
    }

    /**
     * Gets the table instance associated with the specified class.
     *
     * @param <T> the type of the table.
     * @param clazz the class representing the table.
     * @return the table instance associated with the class.
     */
    @SuppressWarnings("unchecked")
    public <T> AbstractTable<T> getTable(Class<T> clazz) {
        return (AbstractTable<T>) tables.get(clazz);
    }

    /**
     * Reloads the database manager with a new library manager and table registrar.
     *
     * @param manager the new library manager.
     * @param tableRegistrar the new table registrar.
     */
    public void reload(LibraryManager manager, AbstractTableRegistrar tableRegistrar) {
        closeConnection();
        this.manager = manager;
        this.tableRegistrar = tableRegistrar;
        initialize();
    }

    /**
     * Closes the current connection to the database.
     */
    public void closeConnection() {
        try {
            if (connection != null && !connection.isClosed()) {
                connection.close();
            }
        } catch (SQLException e) {
            ErrorLogger.log(manager.getPlugin(), e, "Failed to close database connection");
        }
    }


    @FunctionalInterface
    public interface SqlWork<T> {
        T run(SqlSession session) throws SQLException;
    }

    private volatile java.util.concurrent.ThreadPoolExecutor sqlExecutor;
    private volatile boolean sqlShutdown;

    private synchronized java.util.concurrent.ThreadPoolExecutor sqlExecutor() {
        if (sqlShutdown) {
            throw new java.util.concurrent.RejectedExecutionException("Database manager is shut down");
        }
        if (sqlExecutor == null || sqlExecutor.isShutdown()) {
            sqlExecutor = new java.util.concurrent.ThreadPoolExecutor(
                1, 1, 30, java.util.concurrent.TimeUnit.SECONDS,
                new java.util.concurrent.ArrayBlockingQueue<>(256),
                task -> {
                    Thread thread = new Thread(task, "AnhyDatabase");
                    thread.setDaemon(true);
                    return thread;
                });
            sqlExecutor.allowCoreThreadTimeOut(true);
        }
        return sqlExecutor;
    }

    /** Uses the manager's existing connection without transferring ownership. */
    public <T> T withSession(SqlWork<T> work) throws SQLException {
        java.util.Objects.requireNonNull(work, "work");
        Connection conn = getConnection();
        if (conn == null) throw new SQLException("No database connection");
        synchronized (conn) {
            SqlSession session = new SqlSession(conn);
            try { return work.run(session); }
            finally { session.invalidate(); }
        }
    }

    public int update(String sql, Object... params) throws SQLException {
        return withSession(session -> session.update(sql, params));
    }

    public <T> java.util.List<T> query(String sql, SqlSession.RowMapper<T> mapper,
                                      Object... params) throws SQLException {
        return withSession(session -> session.query(sql, mapper, params));
    }

    /** Rolls back on failure, preserving the legacy shared connection. */
    public <T> T transaction(SqlWork<T> work) throws SQLException {
        java.util.Objects.requireNonNull(work, "work");
        Connection conn = getConnection();
        if (conn == null) throw new SQLException("No database connection");
        java.util.concurrent.atomic.AtomicReference<T> result =
            new java.util.concurrent.atomic.AtomicReference<>();
        AbstractTable.runTransaction(conn, connection -> {
            SqlSession session = new SqlSession(connection);
            try { result.set(work.run(session)); }
            finally { session.invalidate(); }
        });
        return result.get();
    }

    private static final class SqlTask<T> implements Runnable {
        private final java.util.concurrent.Callable<T> action;
        private final java.util.concurrent.CompletableFuture<T> future =
            new java.util.concurrent.CompletableFuture<>();

        private SqlTask(java.util.concurrent.Callable<T> action) {
            this.action = action;
        }

        @Override
        public void run() {
            if (future.isDone()) return;
            try { future.complete(action.call()); }
            catch (Throwable failure) { future.completeExceptionally(failure); }
        }

        private void cancel() { future.cancel(false); }
    }

    private <T> java.util.concurrent.CompletableFuture<T> submitSql(
            java.util.concurrent.Callable<T> action) {
        SqlTask<T> task = new SqlTask<>(action);
        try {
            sqlExecutor().execute(task);
        } catch (java.util.concurrent.RejectedExecutionException failure) {
            task.future.completeExceptionally(failure);
        }
        return task.future;
    }

    public java.util.concurrent.CompletableFuture<Integer> updateAsync(
            String sql, Object... params) {
        Object[] snapshot = params.clone();
        return submitSql(() -> update(sql, snapshot));
    }

    public <T> java.util.concurrent.CompletableFuture<java.util.List<T>> queryAsync(
            String sql, SqlSession.RowMapper<T> mapper, Object... params) {
        Object[] snapshot = params.clone();
        return submitSql(() -> query(sql, mapper, snapshot));
    }

    public <T> java.util.concurrent.CompletableFuture<T> transactionAsync(SqlWork<T> work) {
        return submitSql(() -> transaction(work));
    }

    /** Explicit forward-only migrations. initializeTables() does not call this. */
    public void applyMigrations(Integer baseline, Migration... migrations) throws SQLException {
        java.util.TreeMap<Integer, Migration> changes = new java.util.TreeMap<>();
        for (Migration step : migrations) {
            java.util.Objects.requireNonNull(step, "migration");
            if (changes.putIfAbsent(step.version(), step) != null)
                throw new IllegalArgumentException("Duplicate migration version " + step.version());
        }
        if (changes.isEmpty()) return;
        if (baseline != null &&
                (baseline < 0 || baseline > 0 && !changes.containsKey(baseline))) {
            throw new IllegalArgumentException("Unknown migration baseline");
        }
        Connection conn = getConnection();
        if (conn == null) throw new SQLException("No database connection");
        boolean sqlite = conn.getMetaData().getDatabaseProductName()
            .toLowerCase(java.util.Locale.ROOT).contains("sqlite");
        SchemaHistory.apply(this, manager.getPluginName(), sqlite, changes, baseline);
    }

    /** Cancels queued SQL work and closes the manager's existing JDBC connection. */
    public synchronized void shutdown() {
        sqlShutdown = true;
        java.util.concurrent.ThreadPoolExecutor executor = sqlExecutor;
        if (executor != null) {
            for (Runnable pending : executor.shutdownNow()) {
                if (pending instanceof SqlTask<?> task) task.cancel();
            }
            sqlExecutor = null;
        }
        closeConnection();
    }

    /**
     * Initializes all tables registered with the table registrar.
     */
    public void initializeTables() {
        tableRegistrar.registerAllTables(this);
        tables.values().forEach(AbstractTable::initialize);
    }
}
