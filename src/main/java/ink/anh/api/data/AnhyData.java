package ink.anh.api.data;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Plugin-local JDBC service. Its module owns the pool and worker threads. */
public final class AnhyData {
    private final HikariDataSource pool;
    private final ThreadPoolExecutor workers;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ThreadLocal<Boolean> active = new ThreadLocal<>();

    AnhyData(HikariDataSource pool, int size, String plugin) {
        this.pool = pool;
        workers = new ThreadPoolExecutor(size, size, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(256), r -> {
                Thread thread = new Thread(r, "AnhyData-" + plugin);
                thread.setDaemon(true);
                return thread;
            });
        workers.allowCoreThreadTimeOut(true);
    }

    @FunctionalInterface
    public interface Work<T> {
        T run(SqlSession session) throws SQLException;
    }

    public int update(String sql, Object... params) throws SQLException {
        return execute(s -> s.update(sql, params), false);
    }

    public <T> List<T> query(String sql, SqlSession.RowMapper<T> mapper, Object... params)
            throws SQLException {
        return execute(s -> s.query(sql, mapper, params), false);
    }

    public <T> T transaction(Work<T> work) throws SQLException {
        return execute(work, true);
    }

    private <T> T execute(Work<T> work, boolean transaction) throws SQLException {
        if (closed.get()) throw new SQLException("AnhyData is closed");
        if (active.get() != null) throw new IllegalStateException("Use the current SQL session");
        active.set(true);
        try (Connection connection = pool.getConnection()) {
            if (transaction) connection.setAutoCommit(false);
            SqlSession session = new SqlSession(connection);
            try {
                T result = work.run(session);
                if (transaction) connection.commit();
                return result;
            } catch (SQLException | RuntimeException | Error failure) {
                if (transaction) {
                    try { connection.rollback(); }
                    catch (SQLException rollback) {
                        failure.addSuppressed(rollback);
                        pool.evictConnection(connection);
                    }
                }
                throw failure;
            } finally {
                session.invalidate();
            }
        } finally {
            active.remove();
        }
    }

    public CompletableFuture<Integer> updateAsync(String sql, Object... params) {
        Object[] copy = params.clone();
        return submit(() -> update(sql, copy));
    }

    public <T> CompletableFuture<List<T>> queryAsync(String sql, SqlSession.RowMapper<T> mapper,
                                                     Object... params) {
        Object[] copy = params.clone();
        return submit(() -> query(sql, mapper, copy));
    }

    public <T> CompletableFuture<T> transactionAsync(Work<T> work) {
        return submit(() -> transaction(work));
    }

    private <T> CompletableFuture<T> submit(Callable<T> action) {
        Task<T> task = new Task<>(action);
        try {
            if (closed.get() || active.get() != null) {
                throw new RejectedExecutionException("Service closed or nested operation");
            }
            workers.execute(task);
        } catch (RejectedExecutionException rejected) {
            task.future.completeExceptionally(rejected);
        }
        return task.future;
    }

    private static final class Task<T> implements Runnable {
        final CompletableFuture<T> future = new CompletableFuture<>();
        final Callable<T> action;

        Task(Callable<T> action) { this.action = action; }

        public void run() {
            if (future.isDone()) return;
            try { future.complete(action.call()); }
            catch (Throwable failure) { future.completeExceptionally(failure); }
        }
    }

    void shutdown() {
        if (!closed.compareAndSet(false, true)) return;
        for (Runnable pending : workers.shutdownNow()) {
            ((Task<?>) pending).future.cancel(false);
        }
        pool.close();
    }
}
