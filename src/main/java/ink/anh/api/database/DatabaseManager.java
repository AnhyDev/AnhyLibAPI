package ink.anh.api.database;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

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
    public synchronized void reload(LibraryManager manager, AbstractTableRegistrar tableRegistrar) {
        closeConnection();
        this.manager = manager;
        this.tableRegistrar = tableRegistrar;
        sqlShutdown = false;
        initialize();
    }

    /**
     * Closes the current connection to the database.
     */
    public synchronized void closeConnection() {
        if (activeConnection != null) {
            throw new IllegalStateException("Cannot close a database inside its SQL callback");
        }
        cancelQueuedWork();
        try {
            if (connection != null && !connection.isClosed()) {
                connection.close();
            }
        } catch (SQLException e) {
            ErrorLogger.log(manager.getPlugin(), e, "Failed to close database connection");
        } finally {
            connection = null;
        }
    }


    @FunctionalInterface
    public interface SqlWork<T> {
        T run(SqlSession session) throws SQLException;
    }

    private final Object queueLock = new Object();
    private ThreadPoolExecutor sqlExecutor;
    private volatile boolean sqlShutdown;
    private volatile long generation;
    // Accessed only under the manager monitor; nested calls reuse the same lease.
    private Connection activeConnection;

    private ThreadPoolExecutor sqlExecutor() {
        if (sqlExecutor == null) {
            sqlExecutor = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(256), task -> {
                    Thread thread = new Thread(task, "AnhyDatabase");
                    thread.setDaemon(true);
                    return thread;
                });
            sqlExecutor.allowCoreThreadTimeOut(true);
        }
        return sqlExecutor;
    }

    @FunctionalInterface
    interface ConnectionWork<T> {
        T run(Connection connection) throws SQLException;
    }

    // The inherited field owns the built-in shared connection. Custom managers
    // returning a new connection on each call retain the legacy close contract.
    protected boolean isSharedConnection(Connection candidate) {
        return candidate == connection;
    }

    synchronized <T> T withConnection(ConnectionWork<T> work) throws SQLException {
        if (activeConnection != null) return work.run(activeConnection);
        if (sqlShutdown) throw new SQLException("Database manager is shut down");
        Connection conn = getConnection();
        if (conn == null || conn.isClosed()) throw new SQLException("No database connection");
        synchronized (conn) {
            try (Connection owned = isSharedConnection(conn) ? null : conn) {
                activeConnection = conn;
                return work.run(conn);
            } finally {
                activeConnection = null;
            }
        }
    }

    /** Returns the result of a callback using the manager's connection. */
    public <T> T withSession(SqlWork<T> work) throws SQLException {
        Objects.requireNonNull(work, "work");
        return withConnection(conn -> {
            SqlSession session = new SqlSession(conn);
            try { return work.run(session); }
            finally { session.invalidate(); }
        });
    }

    public int update(String sql, Object... params) throws SQLException {
        return withSession(session -> session.update(sql, params));
    }

    public <T> List<T> query(String sql, SqlSession.RowMapper<T> mapper,
                                      Object... params) throws SQLException {
        return withSession(session -> session.query(sql, mapper, params));
    }

    /** Rolls back on failure, preserving the legacy shared connection. */
    public <T> T transaction(SqlWork<T> work) throws SQLException {
        Objects.requireNonNull(work, "work");
        return withConnection(conn -> {
            AtomicReference<T> result = new AtomicReference<>();
            AbstractTable.runTransaction(conn, ignored -> {
                SqlSession session = new SqlSession(conn);
                try { result.set(work.run(session)); }
                finally { session.invalidate(); }
            });
            return result.get();
        });
    }

    private static final class SqlTask<T> implements Runnable {
        private final Callable<T> action;
        private final CompletableFuture<T> future =
            new CompletableFuture<>();

        private SqlTask(Callable<T> action) {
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

    private <T> CompletableFuture<T> submitSql(
            Callable<T> action) {
        synchronized (queueLock) {
            if (sqlShutdown || (Thread.holdsLock(this) && activeConnection != null)) {
                return CompletableFuture.failedFuture(new RejectedExecutionException(
                    "Database shut down or async submission inside a SQL callback"));
            }
            long submittedGeneration = generation;
            SqlTask<T> task = new SqlTask<>(() -> {
                synchronized (this) {
                    if (sqlShutdown || submittedGeneration != generation) {
                        throw new CancellationException("Database connection was closed or reloaded");
                    }
                    return action.call();
                }
            });
            try { sqlExecutor().execute(task); }
            catch (RejectedExecutionException failure) { task.future.completeExceptionally(failure); }
            return task.future;
        }
    }

    public CompletableFuture<Integer> updateAsync(
            String sql, Object... params) {
        Object[] snapshot = params.clone();
        return submitSql(() -> update(sql, snapshot));
    }

    public <T> CompletableFuture<List<T>> queryAsync(
            String sql, SqlSession.RowMapper<T> mapper, Object... params) {
        Object[] snapshot = params.clone();
        return submitSql(() -> query(sql, mapper, snapshot));
    }

    public <T> CompletableFuture<T> transactionAsync(SqlWork<T> work) {
        return submitSql(() -> transaction(work));
    }

    /** Explicit forward-only migrations. initializeTables() does not call this. */
    public void applyMigrations(Integer baseline, Migration... migrations) throws SQLException {
        TreeMap<Integer, Migration> changes = new TreeMap<>();
        for (Migration step : migrations) {
            Objects.requireNonNull(step, "migration");
            if (changes.putIfAbsent(step.version(), step) != null)
                throw new IllegalArgumentException("Duplicate migration version " + step.version());
        }
        if (changes.isEmpty()) return;
        if (baseline != null &&
                (baseline < 0 || baseline > 0 && !changes.containsKey(baseline))) {
            throw new IllegalArgumentException("Unknown migration baseline");
        }
        withConnection(conn -> {
            if (!conn.getAutoCommit()) throw new SQLException("Migrations require auto-commit at entry");
            String product = conn.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT);
            boolean sqlite = product.contains("sqlite");
            if (!sqlite && !product.contains("mysql") && !product.contains("mariadb")) {
                throw new SQLException("Unsupported migration database: " + product);
            }
            SchemaHistory.apply(this, manager.getPluginName(), sqlite, changes, baseline);
            return null;
        });
    }

    private void cancelQueuedWork() {
        List<Runnable> pending;
        synchronized (queueLock) {
            generation++;
            if (sqlExecutor == null) {
                pending = List.of();
            } else {
                pending = new java.util.ArrayList<>();
                sqlExecutor.getQueue().drainTo(pending);
                sqlExecutor.shutdown();
            }
            sqlExecutor = null;
        }
        for (Runnable task : pending) {
            if (task instanceof SqlTask<?> sqlTask) sqlTask.cancel();
        }
    }

    /** Cancels queued SQL work, waits for an active managed operation and closes the connection. */
    public void shutdown() {
        if (Thread.holdsLock(this) && activeConnection != null) {
            throw new IllegalStateException("Cannot shut down a database inside its SQL callback");
        }
        // Reject submissions and cancel pending tasks before waiting for active SQL.
        sqlShutdown = true;
        cancelQueuedWork();
        synchronized (this) {
            sqlShutdown = true;
            closeConnection();
        }
    }

    final boolean isSqlShutdown() {
        return sqlShutdown;
    }

    /**
     * Initializes all tables registered with the table registrar.
     */
    public void initializeTables() {
        tableRegistrar.registerAllTables(this);
        tables.values().forEach(AbstractTable::initialize);
    }
}
